package forum.storage;

import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.IOException;

/** Converts a record to bytes and back. */
public interface RecordCodec<T> {

    void write(T record, DataOutput out) throws IOException;

    /**
     * @param in exactly the bytes that were written, so that a codec can tell when an older record
     *     ends before a newer field
     */
    T read(DataInputStream in) throws IOException;
}
