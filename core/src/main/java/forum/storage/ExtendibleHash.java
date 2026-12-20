package forum.storage;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.OptionalLong;

/**
 * Extendible hashing from an int to a long: a lookup reads one directory entry and one bucket.
 *
 * <p>The directory holds {@code 2^globalDepth} bucket addresses. A full bucket splits in two, and the
 * directory doubles only when the bucket already uses every bit of it. The low bits of the key pick
 * the directory entry, which spreads sequential ids evenly.
 */
final class ExtendibleHash implements Closeable {

    private static final int DIRECTORY_HEADER = Integer.BYTES;
    private static final int ENTRY_SIZE = Integer.BYTES + Long.BYTES;

    private final RandomAccessFile directory;
    private final RandomAccessFile buckets;
    private final int bucketCapacity;

    ExtendibleHash(Path directoryPath, Path bucketsPath, int bucketCapacity) throws IOException {
        if (bucketCapacity < 1) {
            throw new IllegalArgumentException("The bucket capacity must be positive");
        }
        this.bucketCapacity = bucketCapacity;
        this.directory = new RandomAccessFile(directoryPath.toFile(), "rw");
        this.buckets = new RandomAccessFile(bucketsPath.toFile(), "rw");
        if (directory.length() == 0) {
            long first = appendBucket(new Bucket(0));
            directory.writeInt(0);
            directory.writeLong(first);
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

    @Override
    public void close() throws IOException {
        try (directory) {
            buckets.close();
        }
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
            directory.seek(DIRECTORY_HEADER + (long) entry * Long.BYTES);
            directory.writeLong(oneAddress);
        }
    }

    private void doubleDirectory(int globalDepth) throws IOException {
        byte[] addresses = new byte[(1 << globalDepth) * Long.BYTES];
        directory.seek(DIRECTORY_HEADER);
        directory.readFully(addresses);
        directory.write(addresses);
        directory.seek(0);
        directory.writeInt(globalDepth + 1);
    }

    private int globalDepth() throws IOException {
        directory.seek(0);
        return directory.readInt();
    }

    private long bucketAddress(int key) throws IOException {
        int entry = key & ((1 << globalDepth()) - 1);
        directory.seek(DIRECTORY_HEADER + (long) entry * Long.BYTES);
        return directory.readLong();
    }

    private Bucket readBucket(long address) throws IOException {
        buckets.seek(address);
        Bucket bucket = new Bucket(buckets.readInt());
        int count = buckets.readInt();
        for (int i = 0; i < count; i++) {
            bucket.set(i, buckets.readInt(), buckets.readLong());
        }
        return bucket;
    }

    private long appendBucket(Bucket bucket) throws IOException {
        long address = buckets.length();
        buckets.setLength(address + 2 * Integer.BYTES + (long) bucketCapacity * ENTRY_SIZE);
        writeBucket(address, bucket);
        return address;
    }

    private void writeBucket(long address, Bucket bucket) throws IOException {
        buckets.seek(address);
        buckets.writeInt(bucket.localDepth);
        buckets.writeInt(bucket.count);
        for (int i = 0; i < bucket.count; i++) {
            buckets.writeInt(bucket.keys[i]);
            buckets.writeLong(bucket.values[i]);
        }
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
