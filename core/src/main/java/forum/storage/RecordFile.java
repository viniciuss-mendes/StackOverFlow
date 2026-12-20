package forum.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Variable-length records in a file, addressed by position.
 *
 * <p>Layout: the last id used (int), then each record as {@code deleted (byte), capacity (int),
 * length (int), bytes}. A record that grows past its capacity moves to the end of the file.
 */
final class RecordFile<T> {

    private static final int FILE_HEADER = Integer.BYTES;
    private static final int RECORD_HEADER = 1 + 2 * Integer.BYTES;
    private static final byte[] NOTHING = {};

    @FunctionalInterface
    interface PositionVisitor {
        void visit(long position) throws IOException;
    }

    private record Header(boolean deleted, int capacity, int length) {}

    private final DataFile file;
    private final RecordCodec<T> codec;

    RecordFile(DataFile file, RecordCodec<T> codec) throws IOException {
        this.file = file;
        this.codec = codec;
        if (file.length() < FILE_HEADER) {
            file.write(0, new byte[FILE_HEADER]);
        }
    }

    /** Reserves and returns the next id. Ids start at 1 and are never reused. */
    int nextId() throws IOException {
        int id = lastId() + 1;
        file.writeInt(0, id);
        return id;
    }

    /** The last id handed out, or 0 when there is none. */
    int lastId() throws IOException {
        return file.readInt(0);
    }

    /** Adds a record and returns its position. */
    long append(T record) throws IOException {
        return append(encode(record));
    }

    T read(long position) throws IOException {
        Header header = header(position);
        if (header.deleted) {
            throw new IOException("The record at " + position + " was deleted");
        }
        byte[] bytes = file.read(position + RECORD_HEADER, header.length);
        return codec.read(new DataInputStream(new ByteArrayInputStream(bytes)));
    }

    /** Replaces a record and returns its position, which changes if it no longer fits. */
    long update(long position, T record) throws IOException {
        byte[] bytes = encode(record);
        Header header = header(position);
        if (bytes.length <= header.capacity) {
            write(position, new Header(false, header.capacity, bytes.length), bytes);
            return position;
        }
        write(position, new Header(true, header.capacity, header.length), NOTHING);
        return append(bytes);
    }

    /**
     * Visits the position of every record, from the start of the file. For files written before there
     * were transactions: what an interrupted write left at the end becomes a deleted record.
     */
    void scan(PositionVisitor visitor) throws IOException {
        long position = FILE_HEADER;
        while (position < file.length()) {
            long left = file.length() - position - RECORD_HEADER;
            Header header = left < 0 ? null : header(position);
            if (header == null || header.capacity < 0 || header.capacity > left) {
                write(position, new Header(true, (int) Math.max(0, left), 0), NOTHING);
                return;
            }
            if (!header.deleted) {
                visitor.visit(position);
            }
            position += RECORD_HEADER + header.capacity;
        }
    }

    private long append(byte[] bytes) throws IOException {
        long position = file.length();
        write(position, new Header(false, bytes.length, bytes.length), bytes);
        return position;
    }

    private Header header(long position) throws IOException {
        ByteBuffer bytes = ByteBuffer.wrap(file.read(position, RECORD_HEADER));
        return new Header(bytes.get() != 0, bytes.getInt(), bytes.getInt());
    }

    private void write(long position, Header header, byte[] content) throws IOException {
        ByteBuffer bytes = ByteBuffer.allocate(RECORD_HEADER + content.length);
        bytes.put((byte) (header.deleted ? 1 : 0));
        bytes.putInt(header.capacity).putInt(header.length).put(content);
        file.write(position, bytes.array());
    }

    private byte[] encode(T record) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        codec.write(record, new DataOutputStream(bytes));
        return bytes.toByteArray();
    }
}
