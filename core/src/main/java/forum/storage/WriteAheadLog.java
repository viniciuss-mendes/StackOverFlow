package forum.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * The transactions that may not have reached their files yet, each one as the new content of the
 * pages it changed.
 *
 * <p>Each entry is {@code magic (int), body length (int), CRC-32 of the body (int), body}. The body
 * starts with a sequence number. An entry cut short by a crash fails the check, and so do the remains
 * of older entries after it.
 */
final class WriteAheadLog {

    /** The new content of a page. The last page of a file may be shorter. */
    record PageImage(String file, long start, byte[] bytes) {}

    private static final int MAGIC = 0x464F5255;
    private static final int HEADER_SIZE = 3 * Integer.BYTES;

    private final Disk.RawFile raw;
    private long length;
    private long sequence;

    WriteAheadLog(Disk.RawFile raw) {
        this.raw = raw;
    }

    long length() {
        return length;
    }

    /** The complete transactions, oldest first. */
    List<List<PageImage>> read() throws IOException {
        List<List<PageImage>> transactions = new ArrayList<>();
        long end = raw.length();
        long position = 0;
        while (position + HEADER_SIZE <= end) {
            byte[] header = new byte[HEADER_SIZE];
            raw.read(position, header);
            ByteBuffer fields = ByteBuffer.wrap(header);
            int magic = fields.getInt();
            int size = fields.getInt();
            int checksum = fields.getInt();
            if (magic != MAGIC || size < Long.BYTES || size > end - position - HEADER_SIZE) {
                break;
            }
            byte[] body = new byte[size];
            raw.read(position + HEADER_SIZE, body);
            long number = ByteBuffer.wrap(body).getLong();
            if (checksum(body) != checksum || (!transactions.isEmpty() && number != sequence + 1)) {
                break;
            }
            sequence = number;
            transactions.add(decode(body));
            position += HEADER_SIZE + size;
        }
        return transactions;
    }

    /** Returns once the transaction is on the device. From then on, it happened. */
    void append(List<DataFile> files) throws IOException {
        byte[] body = encode(sequence + 1, files);
        byte[] entry =
                ByteBuffer.allocate(HEADER_SIZE + body.length)
                        .putInt(MAGIC)
                        .putInt(body.length)
                        .putInt(checksum(body))
                        .put(body)
                        .array();
        raw.write(length, entry, entry.length);
        raw.force();
        length += entry.length;
        sequence++;
    }

    /** Only after every file has been forced to the device. */
    void clear() throws IOException {
        raw.truncate(0);
        raw.force();
        length = 0;
    }

    void close() throws IOException {
        raw.close();
    }

    private static byte[] encode(long sequence, List<DataFile> files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeLong(sequence);
        for (DataFile file : files) {
            for (Map.Entry<Long, byte[]> change : file.changes().entrySet()) {
                long start = change.getKey() * Store.PAGE_SIZE;
                int count = (int) Math.min(Store.PAGE_SIZE, file.length() - start);
                out.writeUTF(file.name());
                out.writeLong(start);
                out.writeInt(count);
                out.write(change.getValue(), 0, count);
            }
        }
        return bytes.toByteArray();
    }

    private static List<PageImage> decode(byte[] body) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        in.readLong();
        List<PageImage> images = new ArrayList<>();
        while (in.available() > 0) {
            String file = in.readUTF();
            long start = in.readLong();
            byte[] content = new byte[in.readInt()];
            in.readFully(content);
            images.add(new PageImage(file, start, content));
        }
        return images;
    }

    private static int checksum(byte[] body) {
        CRC32 crc = new CRC32();
        crc.update(body);
        return (int) crc.getValue();
    }
}
