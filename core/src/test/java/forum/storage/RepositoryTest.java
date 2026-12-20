package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RepositoryTest {

    private record Note(int id, String text) {}

    private static final RecordCodec<Note> CODEC =
            new RecordCodec<>() {
                @Override
                public void write(Note note, DataOutput out) throws IOException {
                    out.writeInt(note.id());
                    out.writeUTF(note.text());
                }

                @Override
                public Note read(DataInputStream in) throws IOException {
                    return new Note(in.readInt(), in.readUTF());
                }
            };

    private final Disk disk = Disk.memory();

    private static Repository<Note> open(Store store) throws IOException {
        return store.write(() -> new Repository<>(store, "notes", CODEC, Note::id));
    }

    private static Void update(Repository<Note> notes, Note note) throws IOException {
        notes.update(note);
        return null;
    }

    /** Records that grow and shrink, and what they should be in the end. */
    private Map<Integer, Note> fill() throws IOException {
        Random random = new Random(11);
        Map<Integer, Note> expected = new HashMap<>();
        try (Store store = new Store(disk)) {
            Repository<Note> notes = open(store);
            for (int i = 1; i <= 200; i++) {
                Note note = store.write(() -> notes.create(id -> new Note(id, "n")));
                assertEquals(i, note.id());
                expected.put(i, note);
            }
            for (int step = 0; step < 2_000; step++) {
                int id = 1 + random.nextInt(200);
                Note note = new Note(id, "x".repeat(random.nextInt(80)));
                store.write(() -> update(notes, note));
                expected.put(id, note);
            }
        }
        return expected;
    }

    @Test
    void recordsGrowShrinkAndSurviveReopening() throws IOException {
        Map<Integer, Note> expected = fill();
        try (Store store = new Store(disk)) {
            Repository<Note> notes = open(store);
            for (Note note : expected.values()) {
                assertEquals(note, notes.get(note.id()));
            }
            assertEquals(201, store.write(() -> notes.create(id -> new Note(id, "next"))).id());
        }
    }

    @Test
    void theIndexCanBeMadeAgainFromRecordsWithATornEnd() throws IOException {
        Map<Integer, Note> expected = fill();
        disk.delete("notes.directory.idx");
        disk.delete("notes.buckets.idx");
        // The start of a record: not deleted, 50 bytes long, and then only two of them.
        Disk.RawFile raw = disk.open("notes.db");
        raw.write(raw.length(), new byte[] {0, 0, 0, 0, 50, 0, 0, 0, 50, 1, 2}, 11);

        try (Store store = new Store(disk)) {
            Repository<Note> notes = open(store);
            for (int round = 0; round < 2; round++) {
                store.write(
                        () -> {
                            notes.indexRecords();
                            return null;
                        });
                for (Note note : expected.values()) {
                    assertEquals(note, notes.get(note.id()));
                }
                // The torn end must not hide what comes after it.
                Note added = store.write(() -> notes.create(id -> new Note(id, "next")));
                expected.put(added.id(), added);
            }
        }
    }

    @Test
    void reportsMissingRecords() throws IOException {
        try (Store store = new Store(disk)) {
            Repository<Note> notes = open(store);
            assertEquals(Optional.empty(), notes.find(1));
            assertThrows(NoSuchElementException.class, () -> notes.get(1));
            assertThrows(
                    NoSuchElementException.class,
                    () -> store.write(() -> update(notes, new Note(1, ""))));
        }
    }
}
