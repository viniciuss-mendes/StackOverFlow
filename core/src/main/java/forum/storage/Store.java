package forum.storage;

import java.io.Closeable;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A group of files that change together or not at all.
 *
 * <p>A transaction collects its changes in memory. To commit, the store first writes the new pages to
 * the log and waits for the device, and only then changes the files. If the computer stops half way,
 * the next start finds the transaction complete in the log and repeats it, or incomplete and ignores
 * it. When the log grows past a limit, a checkpoint forces the files to the device and empties it.
 *
 * <p>Safe for several threads: one unit of work runs at a time.
 */
public final class Store implements Closeable {

    /** Everything is read, cached and logged in pages of this size. */
    public static final int PAGE_SIZE = 4096;

    static final String LOG_NAME = "log.wal";
    private static final String VERSION_NAME = "version.db";

    private static final int DEFAULT_CACHE_PAGES = 2_048;
    private static final long DEFAULT_LOG_LIMIT = 4L << 20;

    /** Something to do with the files. */
    @FunctionalInterface
    public interface Work<T> {
        T run() throws IOException;
    }

    /**
     * @param cacheHits pages found in memory since the start
     * @param diskReads pages read from the files since the start
     * @param commits transactions committed since the start
     * @param logBytes size of the log, to be emptied by the next checkpoint
     * @param recovered transactions that the last start repeated from the log
     */
    public record Stats(
            long cacheHits, long diskReads, long commits, long logBytes, int recovered) {}

    private record PageKey(String file, long number) {}

    private final ReentrantLock lock = new ReentrantLock();
    private final Disk disk;
    private final WriteAheadLog log;
    private final long logLimit;
    private final Map<String, DataFile> files = new TreeMap<>();
    private final Map<PageKey, byte[]> cache;
    private final int recovered;

    private boolean writing;
    private boolean broken;
    private long cacheHits;
    private long diskReads;
    private long commits;

    public Store(Disk disk) throws IOException {
        this(disk, DEFAULT_CACHE_PAGES, DEFAULT_LOG_LIMIT);
    }

    Store(Disk disk, int cachePages, long logLimit) throws IOException {
        this.disk = disk;
        this.logLimit = logLimit;
        this.cache =
                new LinkedHashMap<>(16, 0.75f, true) {
                    private static final long serialVersionUID = 1L;

                    @Override
                    protected boolean removeEldestEntry(Map.Entry<PageKey, byte[]> eldest) {
                        return size() > cachePages;
                    }
                };
        this.log = new WriteAheadLog(disk.open(LOG_NAME));
        try {
            this.recovered = recover();
        } catch (IOException | RuntimeException e) {
            log.close();
            throw e;
        }
    }

    /** Runs work that only reads, while nothing else changes the files. */
    public <T> T read(Work<T> work) throws IOException {
        lock.lock();
        try {
            requireUsable();
            return work.run();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Runs work that changes the files, and commits it. If the work throws, nothing changes. Inside
     * another transaction, joins it.
     */
    public <T> T write(Work<T> work) throws IOException {
        lock.lock();
        try {
            requireUsable();
            if (writing) {
                return work.run();
            }
            writing = true;
            T result;
            try {
                result = work.run();
                commit();
            } finally {
                files.values().forEach(DataFile::discard);
                writing = false;
            }
            return result;
        } finally {
            lock.unlock();
        }
    }

    /** What the program that uses the store wrote with {@link #setVersion}, or 0. */
    public int version() throws IOException {
        DataFile file = file(VERSION_NAME);
        return file.length() == 0 ? 0 : file.readInt(0);
    }

    /** Marks the format of the files, as part of the current transaction. */
    public void setVersion(int version) throws IOException {
        file(VERSION_NAME).writeInt(0, version);
    }

    /** The size of a file, in bytes. */
    public long sizeOf(String name) throws IOException {
        return file(name).length();
    }

    public Stats stats() {
        lock.lock();
        try {
            return new Stats(cacheHits, diskReads, commits, log.length(), recovered);
        } finally {
            lock.unlock();
        }
    }

    /** Leaves the log empty, so that the next start has nothing to repeat. */
    @Override
    public void close() throws IOException {
        lock.lock();
        try {
            if (!broken) {
                checkpoint();
            }
        } finally {
            broken = true;
            try {
                closeFiles();
            } finally {
                lock.unlock();
            }
        }
    }

    DataFile file(String name) throws IOException {
        DataFile file = files.get(name);
        if (file == null) {
            file = new DataFile(this, name, disk.open(name));
            files.put(name, file);
        }
        return file;
    }

    void requireTransaction() {
        if (!writing || !lock.isHeldByCurrentThread()) {
            throw new IllegalStateException("Writing needs a transaction");
        }
    }

    byte[] load(String file, long number, Work<byte[]> read) throws IOException {
        PageKey key = new PageKey(file, number);
        byte[] page = cache.get(key);
        if (page != null) {
            cacheHits++;
            return page;
        }
        page = read.run();
        diskReads++;
        cache.put(key, page);
        return page;
    }

    void cache(String file, long number, byte[] page) {
        cache.put(new PageKey(file, number), page);
    }

    private void commit() throws IOException {
        List<DataFile> changed = files.values().stream().filter(DataFile::hasChanges).toList();
        if (changed.isEmpty()) {
            return;
        }
        // After a failure here, nobody knows what reached the device. Only a new start can tell.
        broken = true;
        log.append(changed);
        for (DataFile file : changed) {
            file.apply();
        }
        commits++;
        if (log.length() > logLimit) {
            checkpoint();
        }
        broken = false;
    }

    private void checkpoint() throws IOException {
        if (log.length() == 0) {
            return;
        }
        for (DataFile file : files.values()) {
            file.force();
        }
        log.clear();
    }

    private int recover() throws IOException {
        List<List<WriteAheadLog.PageImage>> transactions = log.read();
        Map<String, Disk.RawFile> touched = new TreeMap<>();
        try {
            for (List<WriteAheadLog.PageImage> transaction : transactions) {
                for (WriteAheadLog.PageImage image : transaction) {
                    Disk.RawFile raw = touched.get(image.file());
                    if (raw == null) {
                        raw = disk.open(image.file());
                        touched.put(image.file(), raw);
                    }
                    raw.write(image.start(), image.bytes(), image.bytes().length);
                }
            }
            for (Disk.RawFile raw : touched.values()) {
                raw.force();
            }
        } finally {
            for (Disk.RawFile raw : touched.values()) {
                raw.close();
            }
        }
        log.clear();
        return transactions.size();
    }

    private void requireUsable() throws IOException {
        if (broken) {
            throw new IOException("The store is closed, or a write to it failed");
        }
    }

    private void closeFiles() throws IOException {
        IOException failure = null;
        for (DataFile file : files.values()) {
            try {
                file.close();
            } catch (IOException e) {
                failure = e;
            }
        }
        log.close();
        if (failure != null) {
            throw failure;
        }
    }
}
