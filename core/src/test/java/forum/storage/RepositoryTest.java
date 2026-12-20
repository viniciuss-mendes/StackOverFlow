package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
                public Note read(DataInput in) throws IOException {
                    return new Note(in.readInt(), in.readUTF());
                }
            };

    @TempDir Path folder;

    private Repository<Note> open() throws IOException {
        return new Repository<>(folder, "notes", CODEC, Note::id);
    }

    @Test
    void recordsGrowShrinkAndSurviveReopening() throws IOException {
        Random random = new Random(11);
        Map<Integer, Note> expected = new HashMap<>();
        try (Repository<Note> notes = open()) {
            for (int i = 1; i <= 200; i++) {
                Note note = notes.create(id -> new Note(id, "n"));
                assertEquals(i, note.id());
                expected.put(i, note);
            }
            for (int step = 0; step < 2_000; step++) {
                int id = 1 + random.nextInt(200);
                Note note = new Note(id, "x".repeat(random.nextInt(80)));
                notes.update(note);
                expected.put(id, note);
            }
        }
        try (Repository<Note> notes = open()) {
            for (Note note : expected.values()) {
                assertEquals(note, notes.get(note.id()));
            }
            assertEquals(201, notes.create(id -> new Note(id, "next")).id());
        }
    }

    @Test
    void reportsMissingRecords() throws IOException {
        try (Repository<Note> notes = open()) {
            assertEquals(Optional.empty(), notes.find(1));
            assertThrows(NoSuchElementException.class, () -> notes.get(1));
            assertThrows(NoSuchElementException.class, () -> notes.update(new Note(1, "")));
        }
    }
}
