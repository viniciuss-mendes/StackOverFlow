package forum.storage;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

/** Records found by id: a {@link RecordFile} with an {@link ExtendibleHash} from id to position. */
public final class Repository<T> implements Closeable {

    private static final int BUCKET_CAPACITY = 32;

    private final String name;
    private final RecordFile<T> records;
    private final ExtendibleHash positions;
    private final ToIntFunction<T> idOf;

    public Repository(Path folder, String name, RecordCodec<T> codec, ToIntFunction<T> idOf)
            throws IOException {
        this.name = name;
        this.idOf = idOf;
        this.records = new RecordFile<>(folder.resolve(name + ".db"), codec);
        this.positions =
                new ExtendibleHash(
                        folder.resolve(name + ".directory.idx"),
                        folder.resolve(name + ".buckets.idx"),
                        BUCKET_CAPACITY);
    }

    /** Stores the record that {@code factory} builds for a new id, and returns it. */
    public T create(IntFunction<T> factory) throws IOException {
        int id = records.nextId();
        T record = factory.apply(id);
        positions.put(id, records.append(record));
        return record;
    }

    public Optional<T> find(int id) throws IOException {
        OptionalLong position = positions.get(id);
        return position.isEmpty()
                ? Optional.empty()
                : Optional.of(records.read(position.getAsLong()));
    }

    /** Like {@link #find}, for ids that come from an index and so must exist. */
    public T get(int id) throws IOException {
        return find(id).orElseThrow(() -> missing(id));
    }

    /** The highest id in use, or 0 when there are no records. Ids are sequential, from 1. */
    public int lastId() throws IOException {
        return records.lastId();
    }

    public void update(T record) throws IOException {
        int id = idOf.applyAsInt(record);
        long position = positions.get(id).orElseThrow(() -> missing(id));
        long updated = records.update(position, record);
        if (updated != position) {
            positions.put(id, updated);
        }
    }

    @Override
    public void close() throws IOException {
        try (records) {
            positions.close();
        }
    }

    private NoSuchElementException missing(int id) {
        return new NoSuchElementException("No record " + id + " in " + name);
    }
}
