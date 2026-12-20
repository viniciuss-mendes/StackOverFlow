package forum.storage;

import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * A disk in memory that loses power at a chosen step. Every write, truncation and force is a step.
 *
 * <p>What was forced survives. Of the rest, {@link #afterPowerLoss} keeps some changes, loses others
 * and cuts others short, in any combination, as a real device may do.
 */
public final class CrashingDisk implements Disk {

    /** Thrown at the step chosen for the crash, and at every one after it. */
    public static final class PowerLossException extends IOException {
        private static final long serialVersionUID = 1L;
    }

    private record Change(long position, byte[] bytes) {
        private static final byte[] TRUNCATION = {};

        private byte[] applyTo(byte[] content, int count) {
            if (bytes == TRUNCATION) {
                return Arrays.copyOf(content, (int) Math.min(content.length, position));
            }
            int end = (int) position + count;
            byte[] result = Arrays.copyOf(content, Math.max(content.length, end));
            System.arraycopy(bytes, 0, result, (int) position, count);
            return result;
        }
    }

    private final Map<String, File> files = new TreeMap<>();
    private final long crashAt;
    private long steps;

    /** A disk that never crashes. */
    public CrashingDisk() {
        this(Long.MAX_VALUE);
    }

    /**
     * @param crashAt the first step that fails, counting from 1
     */
    public CrashingDisk(long crashAt) {
        this.crashAt = crashAt;
    }

    public long steps() {
        return steps;
    }

    /** A new disk, which crashes at a step of its own, with the files as this one left them. */
    public CrashingDisk afterPowerLoss(Random random, long nextCrashAt) {
        CrashingDisk survivor = new CrashingDisk(nextCrashAt);
        files.forEach(
                (name, file) -> {
                    byte[] content = file.forced;
                    for (Change change : file.pending) {
                        int kept =
                                switch (random.nextInt(3)) {
                                    case 0 -> 0;
                                    case 1 -> change.bytes.length;
                                    default -> random.nextInt(change.bytes.length + 1);
                                };
                        if (kept > 0 || change.bytes == Change.TRUNCATION && random.nextBoolean()) {
                            content = change.applyTo(content, kept);
                        }
                    }
                    File copy = survivor.new File();
                    copy.forced = content;
                    copy.current = content;
                    survivor.files.put(name, copy);
                });
        return survivor;
    }

    @Override
    public RawFile open(String name) {
        return files.computeIfAbsent(name, n -> new File());
    }

    @Override
    public void delete(String name) {
        files.remove(name);
    }

    private void step() throws IOException {
        steps++;
        if (steps >= crashAt) {
            throw new PowerLossException();
        }
    }

    private final class File implements RawFile {

        private byte[] forced = {};
        private byte[] current = {};
        private final List<Change> pending = new ArrayList<>();

        @Override
        public long length() {
            return current.length;
        }

        @Override
        public void truncate(long length) throws IOException {
            change(new Change(length, Change.TRUNCATION));
        }

        @Override
        public void read(long position, byte[] target) throws IOException {
            if (position + target.length > current.length) {
                throw new EOFException();
            }
            System.arraycopy(current, (int) position, target, 0, target.length);
        }

        @Override
        public void write(long position, byte[] source, int count) throws IOException {
            change(new Change(position, Arrays.copyOf(source, count)));
        }

        @Override
        public void force() throws IOException {
            step();
            forced = current;
            pending.clear();
        }

        @Override
        public void close() {
            // Closing does not force anything.
        }

        /** The write that the crash interrupts may still reach the device. */
        private void change(Change change) throws IOException {
            pending.add(change);
            step();
            current = change.applyTo(current, change.bytes.length);
        }
    }
}
