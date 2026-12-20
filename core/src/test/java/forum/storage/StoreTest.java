package forum.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import forum.storage.CrashingDisk.PowerLossException;
import java.io.IOException;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StoreTest {

    private static final int FILES = 3;
    private static final int SLOTS = 3_000;

    /** A log so small that checkpoints happen in the middle of the test. */
    private static Store open(Disk disk) throws IOException {
        return new Store(disk, 4, 60_000);
    }

    /** Writes the number all over several files, in one transaction. */
    private static void fill(Store store, int number) throws IOException {
        store.write(
                () -> {
                    for (int i = 0; i < FILES; i++) {
                        DataFile file = store.file("file-" + i);
                        // Grows a little every time, so lengths need to be recovered too.
                        for (int slot = number % 7; slot < SLOTS + number * 10; slot += 700) {
                            while (file.length() < slot * 4L) {
                                file.writeInt(file.length(), 0);
                            }
                            file.writeInt(slot * 4L, number);
                        }
                        file.writeInt(0, number);
                    }
                    return null;
                });
    }

    private static byte[] everything(Store store) throws IOException {
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < FILES; i++) {
            DataFile file = store.file("file-" + i);
            all.append(java.util.Arrays.hashCode(file.read(0, (int) file.length())));
            all.append(':').append(file.length()).append(' ');
        }
        return all.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static int lastNumber(Store store) throws IOException {
        DataFile file = store.file("file-0");
        return file.length() == 0 ? 0 : file.readInt(0);
    }

    /** Stops at every single step of twelve transactions, and again while it recovers. */
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3})
    void aCrashNeverLosesOrSplitsATransaction(long seed) throws IOException {
        int transactions = 12;
        byte[][] states = new byte[transactions + 1][];
        CrashingDisk healthy = new CrashingDisk();
        try (Store store = open(healthy)) {
            states[0] = everything(store);
            for (int number = 1; number <= transactions; number++) {
                fill(store, number);
                states[number] = everything(store);
            }
        }

        Random random = new Random(seed);
        for (long crashAt = 1; crashAt <= healthy.steps(); crashAt++) {
            CrashingDisk disk = new CrashingDisk(crashAt);
            int confirmed = 0;
            try (Store store = open(disk)) {
                for (int number = 1; number <= transactions; number++) {
                    fill(store, number);
                    confirmed = number;
                }
            } catch (PowerLossException e) {
                // As planned.
            }

            CrashingDisk survivor = disk.afterPowerLoss(random, 1 + random.nextInt(6));
            try (Store store = open(survivor)) {
                everything(store);
            } catch (PowerLossException e) {
                // The power failed again, during the recovery.
            }
            try (Store store = open(survivor.afterPowerLoss(random, Long.MAX_VALUE))) {
                int found = lastNumber(store);
                assertTrue(
                        found == confirmed || found == confirmed + 1,
                        "step " + crashAt + ": confirmed " + confirmed + ", found " + found);
                assertArrayEquals(states[found], everything(store), "step " + crashAt);
                // It still works.
                fill(store, found + 1);
                assertEquals(found + 1, lastNumber(store));
            }
        }
    }

    @Test
    void workThatFailsChangesNothing() throws IOException {
        try (Store store = open(Disk.memory())) {
            fill(store, 1);
            byte[] before = everything(store);

            assertThrows(
                    IllegalStateException.class,
                    () ->
                            store.write(
                                    () -> {
                                        store.file("file-0").writeInt(0, 99);
                                        store.file("file-1")
                                                .write(
                                                        store.file("file-1").length(),
                                                        new byte[9_000]);
                                        throw new IllegalStateException("No");
                                    }));

            assertArrayEquals(before, everything(store));
            assertEquals(1, store.stats().commits());
        }
    }

    @Test
    void aTransactionSeesItsOwnChanges() throws IOException {
        try (Store store = open(Disk.memory())) {
            store.write(
                    () -> {
                        DataFile file = store.file("a");
                        file.write(0, new byte[10_000]);
                        file.writeLong(4_092, 123_456_789_012L); // Crosses two pages.
                        assertEquals(123_456_789_012L, file.readLong(4_092));
                        return null;
                    });
            assertEquals(123_456_789_012L, store.file("a").readLong(4_092));
        }
    }

    @Test
    void writingNeedsATransaction() throws IOException {
        try (Store store = open(Disk.memory())) {
            assertThrows(IllegalStateException.class, () -> store.file("a").writeInt(0, 1));
        }
    }

    @Test
    void repeatsWhatWasOnlyInTheLog() throws IOException {
        CrashingDisk disk = new CrashingDisk();
        Store abandoned = new Store(disk);
        fill(abandoned, 1);
        fill(abandoned, 2);

        // The worst case: nothing that was not forced survives.
        Random losesEverything =
                new Random() {
                    private static final long serialVersionUID = 1L;

                    @Override
                    public int nextInt(int bound) {
                        return 0;
                    }
                };
        try (Store store = new Store(disk.afterPowerLoss(losesEverything, Long.MAX_VALUE))) {
            assertEquals(2, store.stats().recovered());
            assertEquals(2, lastNumber(store));
        }
    }

    @Test
    void stopsWorkingAfterAFailedCommit() throws IOException {
        CrashingDisk disk = new CrashingDisk(6);
        Store store = new Store(disk);
        assertThrows(
                IOException.class,
                () -> {
                    for (int number = 1; number < 10; number++) {
                        fill(store, number);
                    }
                });

        assertThrows(IOException.class, () -> store.read(() -> lastNumber(store)));
        assertThrows(IOException.class, () -> fill(store, 1));
        store.close();
    }

    @Test
    void logEntriesWithADamagedByteAreIgnored() throws IOException {
        Disk disk = Disk.memory();
        Store abandoned = new Store(disk);
        fill(abandoned, 1);
        long end = abandoned.stats().logBytes();
        fill(abandoned, 2);

        Disk.RawFile raw = disk.open(Store.LOG_NAME);
        byte[] entry = new byte[1];
        raw.read(end + 500, entry);
        raw.write(end + 500, new byte[] {(byte) ~entry[0]}, 1);

        assertEquals(List.of(1), List.of(new WriteAheadLog(raw).read().size()));
    }
}
