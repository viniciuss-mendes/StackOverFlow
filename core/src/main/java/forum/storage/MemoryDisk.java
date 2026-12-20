package forum.storage;

import java.io.EOFException;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

final class MemoryDisk implements Disk {

    private final Map<String, File> files = new HashMap<>();

    @Override
    public RawFile open(String name) {
        return files.computeIfAbsent(name, n -> new File());
    }

    @Override
    public void delete(String name) {
        files.remove(name);
    }

    private static final class File implements RawFile {

        private byte[] bytes = new byte[0];
        private int length;

        @Override
        public long length() {
            return length;
        }

        @Override
        public void truncate(long newLength) {
            length = (int) Math.min(length, newLength);
            Arrays.fill(bytes, length, bytes.length, (byte) 0);
        }

        @Override
        public void read(long position, byte[] target) throws IOException {
            if (position + target.length > length) {
                throw new EOFException();
            }
            System.arraycopy(bytes, (int) position, target, 0, target.length);
        }

        @Override
        public void write(long position, byte[] source, int count) {
            int end = Math.toIntExact(position + count);
            if (end > bytes.length) {
                bytes = Arrays.copyOf(bytes, Math.max(end, 2 * bytes.length));
            }
            System.arraycopy(source, 0, bytes, (int) position, count);
            length = Math.max(length, end);
        }

        @Override
        public void force() {
            // Nothing outlives the program anyway.
        }

        @Override
        public void close() {
            // Keeps the bytes, so that the file can be opened again.
        }
    }
}
