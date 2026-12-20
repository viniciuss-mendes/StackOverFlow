package forum.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;

/**
 * Variable-length records in a file, addressed by position.
 *
 * <p>Layout: the last id used (int), then each record as {@code deleted (byte), capacity (int),
 * length (int), bytes}. A record that grows past its capacity moves to the end of the file.
 */
final class RecordFile<T> implements Closeable {

    private static final int HEADER_SIZE = Integer.BYTES;
    private static final int CAPACITY_OFFSET = 1;

    private final RandomAccessFile file;
    private final RecordCodec<T> codec;

    RecordFile(Path path, RecordCodec<T> codec) throws IOException {
        this.file = new RandomAccessFile(path.toFile(), "rw");
        this.codec = codec;
        if (file.length() < HEADER_SIZE) {
            file.writeInt(0);
        }
    }

    /** Reserves and returns the next id. Ids start at 1 and are never reused. */
    int nextId() throws IOException {
        int id = lastId() + 1;
        file.seek(0);
        file.writeInt(id);
        return id;
    }

    /** The last id handed out, or 0 when there is none. */
    int lastId() throws IOException {
        file.seek(0);
        return file.readInt();
    }

    /** Adds a record and returns its position. */
    long append(T record) throws IOException {
        return append(encode(record));
    }

    T read(long position) throws IOException {
        file.seek(position);
        if (file.readBoolean()) {
            throw new IOException("The record at " + position + " was deleted");
        }
        file.readInt();
        byte[] bytes = new byte[file.readInt()];
        file.readFully(bytes);
        return codec.read(new DataInputStream(new ByteArrayInputStream(bytes)));
    }

    /** Replaces a record and returns its position, which changes if it no longer fits. */
    long update(long position, T record) throws IOException {
        byte[] bytes = encode(record);
        file.seek(position + CAPACITY_OFFSET);
        int capacity = file.readInt();
        if (bytes.length <= capacity) {
            file.writeInt(bytes.length);
            file.write(bytes);
            return position;
        }
        long moved = append(bytes);
        file.seek(position);
        file.writeBoolean(true);
        return moved;
    }

    @Override
    public void close() throws IOException {
        file.close();
    }

    private long append(byte[] bytes) throws IOException {
        long position = file.length();
        file.seek(position);
        file.writeBoolean(false);
        file.writeInt(bytes.length);
        file.writeInt(bytes.length);
        file.write(bytes);
        return position;
    }

    private byte[] encode(T record) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        codec.write(record, new DataOutputStream(bytes));
        return bytes.toByteArray();
    }
}
