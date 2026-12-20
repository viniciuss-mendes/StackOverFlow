package forum.storage;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

/** Records found by id: a {@link RecordFile} with an {@link ExtendibleHash} from id to position. */
public final class Repository<T> {

    /** Buckets of 512 bytes, so that none crosses two pages. */
    private static final int BUCKET_CAPACITY = 42;

    private final String name;
    private final RecordFile<T> records;
    private final ExtendibleHash positions;
    private final ToIntFunction<T> idOf;

    public Repository(Store store, String name, RecordCodec<T> codec, ToIntFunction<T> idOf)
            throws IOException {
        this.name = name;
        this.idOf = idOf;
        this.records = new RecordFile<>(store.file(name + ".db"), codec);
        this.positions =
                new ExtendibleHash(
                        store.file(name + ".directory.idx"),
                        store.file(name + ".buckets.idx"),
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

    /**
     * Fills the index of positions from the records alone, for files written by version 1. If an
     * interrupted update left two copies of a record, the newer one is further ahead and wins.
     */
    public void indexRecords() throws IOException {
        records.scan(position -> positions.put(idOf.applyAsInt(records.read(position)), position));
    }

    /** How the index goes from the id to the position of the record. */
    public HashLookup lookup(int id) throws IOException {
        return positions.lookup(id);
    }

    private NoSuchElementException missing(int id) {
        return new NoSuchElementException("No record " + id + " in " + name);
    }
}
