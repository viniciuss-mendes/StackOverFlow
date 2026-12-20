package forum.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * A B+ tree on disk that stores pairs of a key and an int, ordered by key and then by value.
 *
 * <p>The same key may have many values, which is how one-to-many relationships are indexed. Leaves
 * are linked, so reading every value of a key follows the list instead of going back up. Pages that
 * become empty go to a free list and are reused.
 *
 * <p>File layout: root address and first free page (longs), then fixed-size pages.
 */
final class BPlusTree<K extends Comparable<K>> implements Closeable {

    private static final long NONE = -1;
    private static final int HEADER_SIZE = 2 * Long.BYTES;

    private final RandomAccessFile file;
    private final KeyType<K> keyType;
    private final int maxEntries;
    private final int pageSize;
    private long root;
    private long firstFree;

    /**
     * @param maxEntries pairs per page. At least 3, so that both halves of a split are usable.
     */
    BPlusTree(Path path, KeyType<K> keyType, int maxEntries) throws IOException {
        if (maxEntries < 3) {
            throw new IllegalArgumentException("A page needs room for at least 3 entries");
        }
        this.keyType = keyType;
        this.maxEntries = maxEntries;
        this.pageSize =
                1
                        + Integer.BYTES
                        + Long.BYTES
                        + maxEntries * (keyType.size() + Integer.BYTES)
                        + (maxEntries + 1) * Long.BYTES;
        this.file = new RandomAccessFile(path.toFile(), "rw");
        if (file.length() == 0) {
            root = HEADER_SIZE;
            firstFree = NONE;
            writeHeader();
            write(new Page<>(root, true));
        } else {
            root = file.readLong();
            firstFree = file.readLong();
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
            root = top.children.get(0);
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

    @Override
    public void close() throws IOException {
        file.close();
    }

    private int minEntries() {
        return maxEntries / 2;
    }

    /** The pages from the root to the leaf where the entry belongs. */
    private List<Step<K>> descend(Entry<K> entry) throws IOException {
        List<Step<K>> path = new ArrayList<>();
        Page<K> page = read(root);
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
        root = newRoot.address;
        writeHeader();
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
        if (firstFree == NONE) {
            long address = file.length();
            file.setLength(address + pageSize);
            return address;
        }
        long address = firstFree;
        firstFree = read(address).next;
        writeHeader();
        return address;
    }

    private void free(Page<K> page) throws IOException {
        Page<K> empty = new Page<>(page.address, true);
        empty.next = firstFree;
        write(empty);
        firstFree = page.address;
        writeHeader();
    }

    private void writeHeader() throws IOException {
        file.seek(0);
        file.writeLong(root);
        file.writeLong(firstFree);
    }

    private void write(Page<K> page) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(pageSize);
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
        out.write(new byte[pageSize - out.size()]);
        file.seek(page.address);
        file.write(bytes.toByteArray());
    }

    private Page<K> read(long address) throws IOException {
        byte[] bytes = new byte[pageSize];
        file.seek(address);
        file.readFully(bytes);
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
            int index = 0;
            while (index < entries.size() && entries.get(index).compareTo(entry) < 0) {
                index++;
            }
            return index;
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
