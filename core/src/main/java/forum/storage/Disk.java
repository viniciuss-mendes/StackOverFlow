package forum.storage;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Where the files live. The rest of the package reaches storage only through here, so that tests can
 * stop it at any write and choose what survives.
 */
public interface Disk {

    /** Opens a file, creating it when it does not exist. */
    RawFile open(String name) throws IOException;

    void delete(String name) throws IOException;

    /** The files of a folder that already exists. */
    static Disk folder(Path folder) {
        return new FolderDisk(folder);
    }

    /** Files that only exist while the program runs. */
    static Disk memory() {
        return new MemoryDisk();
    }

    /** A file as the operating system offers it: a write is only safe after {@link #force()}. */
    interface RawFile extends Closeable {

        long length() throws IOException;

        void truncate(long length) throws IOException;

        /** Fills the whole array. */
        void read(long position, byte[] target) throws IOException;

        void write(long position, byte[] source, int count) throws IOException;

        /** Returns once everything written so far is on the device. */
        void force() throws IOException;
    }
}
