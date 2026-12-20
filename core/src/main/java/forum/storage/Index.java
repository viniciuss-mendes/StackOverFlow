package forum.storage;

import java.io.IOException;
import java.util.List;
import java.util.OptionalInt;

/** From a key to the ids of one or more records, backed by a {@link BPlusTree}. */
public final class Index<K extends Comparable<K>> {

    private final BPlusTree<K> tree;

    public Index(Store store, String name, KeyType<K> keyType) throws IOException {
        this.tree = new BPlusTree<>(store.file(name + ".idx"), keyType);
    }

    /** Adds the id to the key. Adding it twice has no effect. */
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

    /** How many pairs of key and id there are. */
    public long size() throws IOException {
        return tree.size();
    }

    public int height() throws IOException {
        return tree.height();
    }

    /** The nodes that a search for the key reads, from the root to a leaf. */
    public List<TreeNode> pathTo(K key) throws IOException {
        return tree.pathTo(key);
    }

    /**
     * @throws IOException if the tree is damaged
     */
    public void check() throws IOException {
        tree.check();
    }
}
