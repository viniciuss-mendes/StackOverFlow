package forum.storage;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** How a {@link BPlusTree} stores its keys. Every key takes {@link #size()} bytes on disk. */
public interface KeyType<K extends Comparable<K>> {

    KeyType<Integer> INT =
            new KeyType<>() {
                @Override
                public int size() {
                    return Integer.BYTES;
                }

                @Override
                public void write(Integer key, DataOutput out) throws IOException {
                    out.writeInt(key);
                }

                @Override
                public Integer read(DataInput in) throws IOException {
                    return in.readInt();
                }
            };

    /** Text of up to {@code maxBytes} bytes in UTF-8. Longer keys are rejected, never cut. */
    static KeyType<String> text(int maxBytes) {
        return new KeyType<>() {
            @Override
            public int size() {
                return Short.BYTES + maxBytes;
            }

            @Override
            public void write(String key, DataOutput out) throws IOException {
                byte[] bytes = key.getBytes(StandardCharsets.UTF_8);
                if (bytes.length > maxBytes) {
                    throw new IllegalArgumentException("Key longer than " + maxBytes + " bytes");
                }
                out.writeShort(bytes.length);
                out.write(bytes);
                out.write(new byte[maxBytes - bytes.length]);
            }

            @Override
            public String read(DataInput in) throws IOException {
                int length = in.readUnsignedShort();
                byte[] bytes = new byte[maxBytes];
                in.readFully(bytes);
                return new String(bytes, 0, length, StandardCharsets.UTF_8);
            }
        };
    }

    int size();

    void write(K key, DataOutput out) throws IOException;

    K read(DataInput in) throws IOException;
}
