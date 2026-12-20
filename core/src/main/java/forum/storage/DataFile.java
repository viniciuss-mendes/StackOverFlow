package forum.storage;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.TreeMap;

/**
 * A file read and written through the pages of a {@link Store}. What a transaction writes stays in
 * memory, visible to later reads, until the store commits it.
 */
final class DataFile {

    private final Store store;
    private final String name;
    private final Disk.RawFile raw;
    /** Pages changed by the current transaction. */
    private final TreeMap<Long, byte[]> changed = new TreeMap<>();

    private long committedLength;
    private long length;

    DataFile(Store store, String name, Disk.RawFile raw) throws IOException {
        this.store = store;
        this.name = name;
        this.raw = raw;
        this.committedLength = raw.length();
        this.length = committedLength;
    }

    String name() {
        return name;
    }

    long length() {
        return length;
    }

    byte[] read(long position, int count) throws IOException {
        if (position < 0 || count < 0 || position + count > length) {
            throw new EOFException(name + " ends before " + (position + count));
        }
        byte[] result = new byte[count];
        int done = 0;
        while (done < count) {
            long at = position + done;
            int offset = (int) (at % Store.PAGE_SIZE);
            int part = Math.min(count - done, Store.PAGE_SIZE - offset);
            System.arraycopy(page(at / Store.PAGE_SIZE), offset, result, done, part);
            done += part;
        }
        return result;
    }

    /** Overwrites, or adds to the end. There are no holes: the position is never past the end. */
    void write(long position, byte[] bytes) throws IOException {
        store.requireTransaction();
        if (position < 0 || position > length) {
            throw new IllegalArgumentException("Position " + position + " is outside " + name);
        }
        int done = 0;
        while (done < bytes.length) {
            long at = position + done;
            long number = at / Store.PAGE_SIZE;
            int offset = (int) (at % Store.PAGE_SIZE);
            int part = Math.min(bytes.length - done, Store.PAGE_SIZE - offset);
            byte[] page = changed.get(number);
            if (page == null) {
                page = page(number).clone();
                changed.put(number, page);
            }
            System.arraycopy(bytes, done, page, offset, part);
            done += part;
            length = Math.max(length, at + part);
        }
    }

    int readInt(long position) throws IOException {
        return ByteBuffer.wrap(read(position, Integer.BYTES)).getInt();
    }

    void writeInt(long position, int value) throws IOException {
        write(position, ByteBuffer.allocate(Integer.BYTES).putInt(value).array());
    }

    long readLong(long position) throws IOException {
        return ByteBuffer.wrap(read(position, Long.BYTES)).getLong();
    }

    void writeLong(long position, long value) throws IOException {
        write(position, ByteBuffer.allocate(Long.BYTES).putLong(value).array());
    }

    boolean hasChanges() {
        return !changed.isEmpty();
    }

    Map<Long, byte[]> changes() {
        return changed;
    }

    /** Copies to the file what the log already holds. */
    void apply() throws IOException {
        for (Map.Entry<Long, byte[]> change : changed.entrySet()) {
            long start = change.getKey() * Store.PAGE_SIZE;
            int count = (int) Math.min(Store.PAGE_SIZE, length - start);
            raw.write(start, change.getValue(), count);
            store.cache(name, change.getKey(), change.getValue());
        }
        committedLength = length;
        changed.clear();
    }

    void discard() {
        length = committedLength;
        changed.clear();
    }

    void force() throws IOException {
        raw.force();
    }

    void close() throws IOException {
        raw.close();
    }

    private byte[] page(long number) throws IOException {
        byte[] page = changed.get(number);
        return page != null ? page : store.load(name, number, () -> readRaw(number));
    }

    /** The bytes after the end of the file are zeros. */
    private byte[] readRaw(long number) throws IOException {
        byte[] page = new byte[Store.PAGE_SIZE];
        long start = number * Store.PAGE_SIZE;
        int count = (int) Math.max(0, Math.min(Store.PAGE_SIZE, committedLength - start));
        if (count > 0) {
            byte[] bytes = new byte[count];
            raw.read(start, bytes);
            System.arraycopy(bytes, 0, page, 0, count);
        }
        return page;
    }
}
