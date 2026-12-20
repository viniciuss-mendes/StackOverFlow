package forum.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.OptionalInt;

/**
 * A B+ tree on disk that stores pairs of a key and an int, ordered by key and then by value.
 *
 * <p>The same key may have many values, which is how one-to-many relationships are indexed. Leaves
 * are linked, so reading every value of a key follows the list instead of going back up. Pages that
 * become empty go to a free list and are reused.
 *
 * <p>File layout: root address, first free page and number of pairs (longs), then the nodes. Header and
 * nodes start at multiples of the page size of the store, so visiting a node reads one page.
 */
final class BPlusTree<K extends Comparable<K>> {

    private static final long NONE = -1;
    private static final int NODE_HEADER = 1 + Integer.BYTES + Long.BYTES;

    private final DataFile file;
    private final KeyType<K> keyType;
    private final int maxEntries;

    /** A tree whose nodes have as many pairs as fit in a page of the store. */
    BPlusTree(DataFile file, KeyType<K> keyType) throws IOException {
        this(file, keyType, (Store.PAGE_SIZE - NODE_HEADER - Long.BYTES) / slotSize(keyType));
    }

    /**
     * @param maxEntries pairs per node. At least 3, so that both halves of a split are usable.
     */
    BPlusTree(DataFile file, KeyType<K> keyType, int maxEntries) throws IOException {
        if (maxEntries < 3) {
            throw new IllegalArgumentException("A node needs room for at least 3 entries");
        }
        int needed = NODE_HEADER + maxEntries * slotSize(keyType) + Long.BYTES;
        if (needed > Store.PAGE_SIZE) {
            throw new IllegalArgumentException("A node must fit in a page");
        }
        this.file = file;
        this.keyType = keyType;
        this.maxEntries = maxEntries;
        if (file.length() == 0) {
            file.write(0, new byte[Store.PAGE_SIZE]);
            setRoot(Store.PAGE_SIZE);
            setFirstFree(NONE);
            write(new Page<>(Store.PAGE_SIZE, true));
        }
    }

    /** Adds the pair. Returns false if it was already there. */
    boolean add(K key, int value) throws IOException {
        Entry<K> entry = new Entry<>(key, value);
        List<Step<K>> path = descend(entry);
        Page<K> leaf = path.get(path.size() - 1).page;
        int position = leaf.lowerBound(entry);
        if (leaf.hasAt(position, entry)) {
            return false;
        }
        leaf.entries.add(position, entry);
        setSize(size() + 1);

        for (int level = path.size() - 1; level >= 0; level--) {
            Page<K> page = path.get(level).page;
            if (page.entries.size() <= maxEntries) {
                write(page);
                return true;
            }
            Split<K> split = split(page);
            if (level == 0) {
                growRoot(page, split);
            } else {
                Step<K> parent = path.get(level - 1);
                parent.page.entries.add(parent.child, split.separator);
                parent.page.children.add(parent.child + 1, split.right);
            }
        }
        return true;
    }

    /** Removes the pair. Returns false if it was not there. */
    boolean remove(K key, int value) throws IOException {
        Entry<K> entry = new Entry<>(key, value);
        List<Step<K>> path = descend(entry);
        Page<K> leaf = path.get(path.size() - 1).page;
        int position = leaf.lowerBound(entry);
        if (!leaf.hasAt(position, entry)) {
            return false;
        }
        leaf.entries.remove(position);
        setSize(size() - 1);

        for (int level = path.size() - 1; level > 0; level--) {
            Page<K> page = path.get(level).page;
            if (page.entries.size() >= minEntries()) {
                write(page);
                return true;
            }
            rebalance(path.get(level - 1), page);
        }

        Page<K> top = path.get(0).page;
        if (!top.leaf && top.entries.isEmpty()) {
            setRoot(top.children.get(0));
            free(top);
        } else {
            write(top);
        }
        return true;
    }

    /** Every value of the key, in ascending order. */
    List<Integer> findAll(K key) throws IOException {
        Entry<K> lowest = new Entry<>(key, Integer.MIN_VALUE);
        List<Step<K>> path = descend(lowest);
        Page<K> leaf = path.get(path.size() - 1).page;
        int position = leaf.lowerBound(lowest);

        List<Integer> values = new ArrayList<>();
        while (true) {
            for (; position < leaf.entries.size(); position++) {
                Entry<K> entry = leaf.entries.get(position);
                if (entry.key.compareTo(key) != 0) {
                    return values;
                }
                values.add(entry.value);
            }
            if (leaf.next == NONE) {
                return values;
            }
            leaf = read(leaf.next);
            position = 0;
        }
    }

    /** The lowest value of the key. For a unique key, its only value. */
    OptionalInt findFirst(K key) throws IOException {
        return findAll(key).stream().mapToInt(Integer::intValue).findFirst();
    }

    /** How many pairs there are. */
    long size() throws IOException {
        return file.readLong(2 * Long.BYTES);
    }

    /** Visits every pair, in order. */
    void forEach(Visitor<K> visitor) throws IOException {
        Page<K> page = read(root());
        while (!page.leaf) {
            page = read(page.children.get(0));
        }
        while (true) {
            for (Entry<K> entry : page.entries) {
                visitor.visit(entry.key, entry.value);
            }
            if (page.next == NONE) {
                return;
            }
            page = read(page.next);
        }
    }

    /** Nodes from the root to a leaf. */
    int height() throws IOException {
        int height = 1;
        for (Page<K> page = read(root()); !page.leaf; page = read(page.children.get(0))) {
            height++;
        }
        return height;
    }

    /** Every node, level by level from the root and from left to right. */
    List<TreeNode> nodes() throws IOException {
        List<TreeNode> nodes = new ArrayList<>();
        Deque<Long> pending = new ArrayDeque<>(List.of(root()));
        while (!pending.isEmpty()) {
            Page<K> page = read(pending.remove());
            nodes.add(describe(page));
            pending.addAll(page.children);
        }
        return nodes;
    }

    /** The nodes that a search for the key reads, from the root to its first leaf. */
    List<TreeNode> pathTo(K key) throws IOException {
        List<TreeNode> path = new ArrayList<>();
        for (Step<K> step : descend(new Entry<>(key, Integer.MIN_VALUE))) {
            path.add(describe(step.page));
        }
        return path;
    }

    /**
     * Checks order, fill, depth, links between leaves and the number of pairs.
     *
     * @throws IOException if something is wrong
     */
    void check() throws IOException {
        List<Long> leaves = new ArrayList<>();
        long pairs = check(read(root()), null, null, true, height(), leaves);
        for (int i = 0; i < leaves.size(); i++) {
            long expected = i + 1 < leaves.size() ? leaves.get(i + 1) : NONE;
            require(read(leaves.get(i)).next == expected, "broken link after " + leaves.get(i));
        }
        require(pairs == size(), "it counts " + size() + " pairs, but has " + pairs);
    }

    /** Checks a node and those below it, whose pairs go from one limit up to the other. */
    private long check(
            Page<K> page, Entry<K> from, Entry<K> to, boolean isRoot, int level, List<Long> leaves)
            throws IOException {
        require(page.leaf == (level == 1), "leaves at different depths");
        require(page.entries.size() <= maxEntries, "node too full at " + page.address);
        require(isRoot || page.entries.size() >= minEntries(), "node too empty at " + page.address);
        Entry<K> previous = null;
        for (Entry<K> entry : page.entries) {
            boolean inOrder =
                    (previous == null || previous.compareTo(entry) < 0)
                            && (from == null || from.compareTo(entry) <= 0)
                            && (to == null || entry.compareTo(to) < 0);
            require(inOrder, "pairs out of order at " + page.address);
            previous = entry;
        }
        if (page.leaf) {
            leaves.add(page.address);
            return page.entries.size();
        }
        long pairs = 0;
        for (int i = 0; i < page.children.size(); i++) {
            Entry<K> low = i == 0 ? from : page.entries.get(i - 1);
            Entry<K> high = i == page.entries.size() ? to : page.entries.get(i);
            pairs += check(read(page.children.get(i)), low, high, false, level - 1, leaves);
        }
        return pairs;
    }

    private void require(boolean condition, String problem) throws IOException {
        if (!condition) {
            throw new IOException("Damaged tree " + file.name() + ": " + problem);
        }
    }

    private static TreeNode describe(Page<?> page) {
        return new TreeNode(
                page.address / Store.PAGE_SIZE,
                page.leaf,
                page.entries.stream().map(entry -> String.valueOf(entry.key)).toList(),
                page.entries.stream().map(entry -> entry.value).toList(),
                page.children.stream().map(child -> child / Store.PAGE_SIZE).toList());
    }

    private static int slotSize(KeyType<?> keyType) {
        return keyType.size() + Integer.BYTES + Long.BYTES;
    }

    private int minEntries() {
        return maxEntries / 2;
    }

    /** The pages from the root to the leaf where the entry belongs. */
    private List<Step<K>> descend(Entry<K> entry) throws IOException {
        List<Step<K>> path = new ArrayList<>();
        Page<K> page = read(root());
        while (!page.leaf) {
            int child = page.childFor(entry);
            path.add(new Step<>(page, child));
            page = read(page.children.get(child));
        }
        path.add(new Step<>(page, -1));
        return path;
    }

    private void growRoot(Page<K> left, Split<K> split) throws IOException {
        Page<K> newRoot = new Page<>(allocate(), false);
        newRoot.entries.add(split.separator);
        newRoot.children.add(left.address);
        newRoot.children.add(split.right);
        write(newRoot);
        setRoot(newRoot.address);
    }

    private Split<K> split(Page<K> page) throws IOException {
        Page<K> right = new Page<>(allocate(), page.leaf);
        int middle = page.entries.size() / 2;
        Entry<K> separator = page.entries.get(middle);
        if (page.leaf) {
            moveTail(page.entries, middle, right.entries);
            right.next = page.next;
            page.next = right.address;
        } else {
            // Between internal pages the separator moves up instead of being copied.
            moveTail(page.entries, middle + 1, right.entries);
            page.entries.remove(middle);
            moveTail(page.children, middle + 1, right.children);
        }
        write(page);
        write(right);
        return new Split<>(separator, right.address);
    }

    /** Borrows from a sibling, or merges with it when neither has entries to spare. */
    private void rebalance(Step<K> step, Page<K> page) throws IOException {
        Page<K> parent = step.page;
        int child = step.child;
        Page<K> left = child > 0 ? read(parent.children.get(child - 1)) : null;
        if (left != null && left.entries.size() > minEntries()) {
            borrowFromLeft(parent, child, left, page);
            return;
        }
        boolean hasRight = child < parent.entries.size();
        Page<K> right = hasRight ? read(parent.children.get(child + 1)) : null;
        if (right != null && right.entries.size() > minEntries()) {
            borrowFromRight(parent, child, page, right);
        } else if (left != null) {
            merge(parent, child - 1, left, page);
        } else {
            merge(parent, child, page, right);
        }
    }

    private void borrowFromLeft(Page<K> parent, int child, Page<K> left, Page<K> page)
            throws IOException {
        Entry<K> last = left.entries.remove(left.entries.size() - 1);
        Entry<K> separator = parent.entries.set(child - 1, last);
        if (page.leaf) {
            page.entries.add(0, last);
        } else {
            page.entries.add(0, separator);
            page.children.add(0, left.children.remove(left.children.size() - 1));
        }
        write(left);
        write(page);
    }

    private void borrowFromRight(Page<K> parent, int child, Page<K> page, Page<K> right)
            throws IOException {
        Entry<K> first = right.entries.remove(0);
        if (page.leaf) {
            page.entries.add(first);
            parent.entries.set(child, right.entries.get(0));
        } else {
            page.entries.add(parent.entries.set(child, first));
            page.children.add(right.children.remove(0));
        }
        write(page);
        write(right);
    }

    private void merge(Page<K> parent, int separator, Page<K> left, Page<K> right)
            throws IOException {
        Entry<K> middle = parent.entries.remove(separator);
        parent.children.remove(separator + 1);
        if (left.leaf) {
            left.next = right.next;
        } else {
            left.entries.add(middle);
        }
        left.entries.addAll(right.entries);
        left.children.addAll(right.children);
        write(left);
        free(right);
    }

    private static <E> void moveTail(List<E> from, int start, List<E> to) {
        List<E> tail = from.subList(start, from.size());
        to.addAll(tail);
        tail.clear();
    }

    private long allocate() throws IOException {
        long address = firstFree();
        if (address == NONE) {
            address = file.length();
            file.write(address, new byte[Store.PAGE_SIZE]);
        } else {
            setFirstFree(read(address).next);
        }
        return address;
    }

    private void free(Page<K> page) throws IOException {
        Page<K> empty = new Page<>(page.address, true);
        empty.next = firstFree();
        write(empty);
        setFirstFree(page.address);
    }

    // The header is read every time, and not kept in fields, so that undoing a transaction undoes it.

    private long root() throws IOException {
        return file.readLong(0);
    }

    private void setRoot(long address) throws IOException {
        file.writeLong(0, address);
    }

    private long firstFree() throws IOException {
        return file.readLong(Long.BYTES);
    }

    private void setFirstFree(long address) throws IOException {
        file.writeLong(Long.BYTES, address);
    }

    private void setSize(long size) throws IOException {
        file.writeLong(2 * Long.BYTES, size);
    }

    private void write(Page<K> page) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(Store.PAGE_SIZE);
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeBoolean(page.leaf);
        out.writeInt(page.entries.size());
        out.writeLong(page.next);
        for (Entry<K> entry : page.entries) {
            keyType.write(entry.key, out);
            out.writeInt(entry.value);
        }
        for (long child : page.children) {
            out.writeLong(child);
        }
        out.write(new byte[Store.PAGE_SIZE - out.size()]);
        file.write(page.address, bytes.toByteArray());
    }

    private Page<K> read(long address) throws IOException {
        byte[] bytes = file.read(address, Store.PAGE_SIZE);
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        Page<K> page = new Page<>(address, in.readBoolean());
        int count = in.readInt();
        page.next = in.readLong();
        for (int i = 0; i < count; i++) {
            page.entries.add(new Entry<>(keyType.read(in), in.readInt()));
        }
        for (int i = 0; !page.leaf && i <= count; i++) {
            page.children.add(in.readLong());
        }
        return page;
    }

    @FunctionalInterface
    interface Visitor<K> {
        void visit(K key, int value) throws IOException;
    }

    private record Entry<K extends Comparable<K>>(K key, int value)
            implements Comparable<Entry<K>> {
        @Override
        public int compareTo(Entry<K> other) {
            int byKey = key.compareTo(other.key);
            return byKey != 0 ? byKey : Integer.compare(value, other.value);
        }
    }

    private record Split<K extends Comparable<K>>(Entry<K> separator, long right) {}

    /** A page, and the child that was followed from it. */
    private record Step<K extends Comparable<K>>(Page<K> page, int child) {}

    /** In a leaf, the pairs. In an internal page, the lowest pair of each child after the first. */
    private static final class Page<K extends Comparable<K>> {
        private final long address;
        private final boolean leaf;
        private final List<Entry<K>> entries = new ArrayList<>();
        private final List<Long> children = new ArrayList<>();
        private long next = NONE;

        private Page(long address, boolean leaf) {
            this.address = address;
            this.leaf = leaf;
        }

        /** Index of the first entry that is not lower than the given one. */
        private int lowerBound(Entry<K> entry) {
            int index = Collections.binarySearch(entries, entry);
            return index < 0 ? -index - 1 : index;
        }

        private boolean hasAt(int index, Entry<K> entry) {
            return index < entries.size() && entries.get(index).equals(entry);
        }

        private int childFor(Entry<K> entry) {
            int index = lowerBound(entry);
            return hasAt(index, entry) ? index + 1 : index;
        }
    }
}
