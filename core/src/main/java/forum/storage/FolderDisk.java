package forum.storage;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;

record FolderDisk(Path folder) implements Disk {

    @Override
    public RawFile open(String name) throws IOException {
        return new File(new RandomAccessFile(folder.resolve(name).toFile(), "rw"));
    }

    @Override
    public void delete(String name) throws IOException {
        Files.deleteIfExists(folder.resolve(name));
    }

    /** Not a FileChannel, which closes itself when the thread that uses it is interrupted. */
    private record File(RandomAccessFile file) implements RawFile {

        @Override
        public long length() throws IOException {
            return file.length();
        }

        @Override
        public void truncate(long length) throws IOException {
            file.setLength(length);
        }

        @Override
        public void read(long position, byte[] target) throws IOException {
            file.seek(position);
            file.readFully(target);
        }

        @Override
        public void write(long position, byte[] source, int count) throws IOException {
            file.seek(position);
            file.write(source, 0, count);
        }

        @Override
        public void force() throws IOException {
            file.getFD().sync();
        }

        @Override
        public void close() throws IOException {
            file.close();
        }
    }
}
