package forum.storage;

import java.io.IOException;
import java.util.List;

/**
 * A small {@link BPlusTree} in memory, to watch it change one operation at a time. It is the same code
 * that indexes the forum, only with room for fewer keys in each node.
 */
public final class TreeLab {

    private final Store store;
    private final BPlusTree<Integer> tree;

    /**
     * @param maxKeys keys per node, at least 3
     */
    public TreeLab(int maxKeys) throws IOException {
        this.store = new Store(Disk.memory());
        this.tree = store.write(() -> new BPlusTree<>(store.file("lab"), KeyType.INT, maxKeys));
    }

    /** Returns false if the key was already there. */
    public boolean add(int key) throws IOException {
        return store.write(() -> tree.add(key, 0));
    }

    /** Returns false if the key was not there. */
    public boolean remove(int key) throws IOException {
        return store.write(() -> tree.remove(key, 0));
    }

    /** Every node, level by level from the root and from left to right. */
    public List<TreeNode> nodes() throws IOException {
        return tree.nodes();
    }

    /** The nodes that a search for the key reads, from the root to a leaf. */
    public List<TreeNode> pathTo(int key) throws IOException {
        return tree.pathTo(key);
    }
}
