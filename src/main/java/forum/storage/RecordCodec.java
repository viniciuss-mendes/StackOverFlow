package forum.storage;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** Converts a record to bytes and back. */
public interface RecordCodec<T> {

    void write(T record, DataOutput out) throws IOException;

    T read(DataInput in) throws IOException;
}
