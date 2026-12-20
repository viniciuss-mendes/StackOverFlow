package forum.storage;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

/** From a key to the ids of one or more records, backed by a {@link BPlusTree}. */
public final class Index<K extends Comparable<K>> implements Closeable {

    private static final int ENTRIES_PER_PAGE = 32;

    private final BPlusTree<K> tree;

    public Index(Path path, KeyType<K> keyType) throws IOException {
        this.tree = new BPlusTree<>(path, keyType, ENTRIES_PER_PAGE);
    }

    public void add(K key, int id) throws IOException {
        tree.add(key, id);
    }

    /** Every id of the key, in ascending order. */
    public List<Integer> findAll(K key) throws IOException {
        return tree.findAll(key);
    }

    public OptionalInt findFirst(K key) throws IOException {
        return tree.findFirst(key);
    }

    @Override
    public void close() throws IOException {
        tree.close();
    }
}
