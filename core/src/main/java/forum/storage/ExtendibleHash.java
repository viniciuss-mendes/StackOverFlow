package forum.storage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.OptionalLong;

/**
 * Extendible hashing from an int to a long: a lookup reads one directory entry and one bucket.
 *
 * <p>The directory holds {@code 2^globalDepth} bucket addresses. A full bucket splits in two, and the
 * directory doubles only when the bucket already uses every bit of it. The low bits of the key pick
 * the directory entry, which spreads sequential ids evenly.
 */
final class ExtendibleHash {

    private static final int DIRECTORY_HEADER = Integer.BYTES;
    private static final int ENTRY_SIZE = Integer.BYTES + Long.BYTES;

    private final DataFile directory;
    private final DataFile buckets;
    private final int bucketCapacity;

    ExtendibleHash(DataFile directory, DataFile buckets, int bucketCapacity) throws IOException {
        if (bucketCapacity < 1) {
            throw new IllegalArgumentException("The bucket capacity must be positive");
        }
        this.bucketCapacity = bucketCapacity;
        this.directory = directory;
        this.buckets = buckets;
        if (directory.length() == 0) {
            long first = appendBucket(new Bucket(0));
            directory.writeInt(0, 0);
            directory.writeLong(DIRECTORY_HEADER, first);
        }
    }

    OptionalLong get(int key) throws IOException {
        Bucket bucket = readBucket(bucketAddress(key));
        int index = bucket.indexOf(key);
        return index < 0 ? OptionalLong.empty() : OptionalLong.of(bucket.values[index]);
    }

    /** Adds the key, or replaces its value. */
    void put(int key, long value) throws IOException {
        while (true) {
            long address = bucketAddress(key);
            Bucket bucket = readBucket(address);
            int index = bucket.indexOf(key);
            if (index >= 0 || bucket.count < bucketCapacity) {
                bucket.set(index >= 0 ? index : bucket.count, key, value);
                writeBucket(address, bucket);
                return;
            }
            split(key, address, bucket);
        }
    }

    /** How {@link #get} goes from the key to the value. */
    HashLookup lookup(int key) throws IOException {
        long address = bucketAddress(key);
        Bucket bucket = readBucket(address);
        int index = bucket.indexOf(key);
        return new HashLookup(
                key,
                globalDepth(),
                key & ((1 << globalDepth()) - 1),
                address / bucketSize(),
                bucket.localDepth,
                bucket.count,
                bucketCapacity,
                index < 0 ? OptionalLong.empty() : OptionalLong.of(bucket.values[index]));
    }

    private void split(int key, long address, Bucket full) throws IOException {
        int globalDepth = globalDepth();
        if (full.localDepth == globalDepth) {
            doubleDirectory(globalDepth);
            globalDepth++;
        }

        int newBit = 1 << full.localDepth;
        Bucket zero = new Bucket(full.localDepth + 1);
        Bucket one = new Bucket(full.localDepth + 1);
        for (int i = 0; i < full.count; i++) {
            Bucket target = (full.keys[i] & newBit) == 0 ? zero : one;
            target.set(target.count, full.keys[i], full.values[i]);
        }
        long oneAddress = appendBucket(one);
        writeBucket(address, zero);

        // Entries that shared the old bucket and have the new bit set now point to the new one.
        int suffix = key & (newBit - 1);
        for (int entry = suffix | newBit; entry < 1 << globalDepth; entry += newBit << 1) {
            directory.writeLong(DIRECTORY_HEADER + (long) entry * Long.BYTES, oneAddress);
        }
    }

    private void doubleDirectory(int globalDepth) throws IOException {
        byte[] addresses = directory.read(DIRECTORY_HEADER, (1 << globalDepth) * Long.BYTES);
        directory.write(directory.length(), addresses);
        directory.writeInt(0, globalDepth + 1);
    }

    private int globalDepth() throws IOException {
        return directory.readInt(0);
    }

    private long bucketAddress(int key) throws IOException {
        int entry = key & ((1 << globalDepth()) - 1);
        return directory.readLong(DIRECTORY_HEADER + (long) entry * Long.BYTES);
    }

    private int bucketSize() {
        return 2 * Integer.BYTES + bucketCapacity * ENTRY_SIZE;
    }

    private Bucket readBucket(long address) throws IOException {
        ByteBuffer bytes = ByteBuffer.wrap(buckets.read(address, bucketSize()));
        Bucket bucket = new Bucket(bytes.getInt());
        int count = bytes.getInt();
        for (int i = 0; i < count; i++) {
            bucket.set(i, bytes.getInt(), bytes.getLong());
        }
        return bucket;
    }

    private long appendBucket(Bucket bucket) throws IOException {
        long address = buckets.length();
        writeBucket(address, bucket);
        return address;
    }

    private void writeBucket(long address, Bucket bucket) throws IOException {
        ByteBuffer bytes = ByteBuffer.allocate(bucketSize());
        bytes.putInt(bucket.localDepth).putInt(bucket.count);
        for (int i = 0; i < bucket.count; i++) {
            bytes.putInt(bucket.keys[i]).putLong(bucket.values[i]);
        }
        buckets.write(address, bytes.array());
    }

    private final class Bucket {
        private final int localDepth;
        private final int[] keys = new int[bucketCapacity];
        private final long[] values = new long[bucketCapacity];
        private int count;

        private Bucket(int localDepth) {
            this.localDepth = localDepth;
        }

        private int indexOf(int key) {
            for (int i = 0; i < count; i++) {
                if (keys[i] == key) {
                    return i;
                }
            }
            return -1;
        }

        /** Writes a pair. An index equal to the count adds it. */
        private void set(int index, int key, long value) {
            keys[index] = key;
            values[index] = value;
            count = Math.max(count, index + 1);
        }
    }
}
