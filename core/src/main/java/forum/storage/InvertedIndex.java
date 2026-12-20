package forum.storage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;

/**
 * An inverted index: from each term to the ids of the records that contain it, each with a weight.
 *
 * <p>The dictionary is a B+ tree from the term to the number of its first block. Blocks hold a fixed
 * number of postings and link to the next block of the same term. The first block also knows the last
 * one, how many postings there are and the highest id, so adding a new record to a common term does
 * not read its whole list. A term without records leaves the dictionary, and its blocks go to a free
 * list that starts at block 0.
 */
public final class InvertedIndex {

    /** A record that contains a term. The weight says how much the term matters in it. */
    public record Posting(int id, int weight) {}

    /** A term and how many records contain it. */
    public record Term(String text, int records) {}

    /** Longest term, in UTF-8 bytes. */
    public static final int MAX_TERM_BYTES = 60;

    /** Blocks of 256 bytes, so that none crosses two pages. */
    private static final int DEFAULT_CAPACITY = 29;

    private static final int NONE = -1;
    private static final int FREE_LIST = 0;
    private static final int HEADER_SIZE = 6 * Integer.BYTES;
    private static final int POSTING_SIZE = 2 * Integer.BYTES;

    private final BPlusTree<String> dictionary;
    private final DataFile blocks;
    private final int blockCapacity;
    private final int blockSize;

    public InvertedIndex(Store store, String name) throws IOException {
        this(store, name, DEFAULT_CAPACITY);
    }

    InvertedIndex(Store store, String name, int blockCapacity) throws IOException {
        this.dictionary =
                new BPlusTree<>(store.file(name + "-terms.idx"), KeyType.text(MAX_TERM_BYTES));
        this.blocks = store.file(name + "-postings.idx");
        this.blockCapacity = blockCapacity;
        this.blockSize = HEADER_SIZE + blockCapacity * POSTING_SIZE;
        if (blocks.length() == 0) {
            write(new Block(FREE_LIST));
        }
    }

    /** Adds the id to the term, or changes its weight. */
    public void add(String term, int id, int weight) throws IOException {
        Posting posting = new Posting(id, weight);
        OptionalInt first = dictionary.findFirst(term);
        if (first.isEmpty()) {
            Block head = newBlock();
            head.last = head.number;
            head.postings.add(posting);
            head.count(1, id);
            write(head);
            dictionary.add(term, head.number);
            return;
        }
        Block head = read(first.getAsInt());
        // A new record has the highest id, so it can go to the end without looking at the others.
        if (id <= head.highest && replace(head, posting)) {
            return;
        }
        Block last = head.last == head.number ? head : read(head.last);
        head.count(1, id);
        if (last.postings.size() == blockCapacity) {
            Block added = newBlock();
            added.postings.add(posting);
            write(added);
            last.next = added.number;
            head.last = added.number;
        } else {
            last.postings.add(posting);
        }
        write(last);
        write(head);
    }

    public void remove(String term, int id) throws IOException {
        OptionalInt first = dictionary.findFirst(term);
        if (first.isEmpty()) {
            return;
        }
        Block head = read(first.getAsInt());
        for (Block block = head; block != null; block = next(block)) {
            if (block.postings.removeIf(posting -> posting.id == id)) {
                head.count(-1, 0);
                write(block);
                write(head);
                if (head.total == 0) {
                    dictionary.remove(term, head.number);
                    release(head);
                }
                return;
            }
        }
    }

    /** The records that contain the term, by ascending id. */
    public List<Posting> find(String term) throws IOException {
        List<Posting> found = new ArrayList<>();
        OptionalInt first = dictionary.findFirst(term);
        if (first.isPresent()) {
            for (Block block = read(first.getAsInt()); block != null; block = next(block)) {
                found.addAll(block.postings);
            }
        }
        found.sort(Comparator.comparingInt(Posting::id));
        return found;
    }

    /** Every term, in order. */
    public List<Term> terms() throws IOException {
        List<Term> terms = new ArrayList<>();
        dictionary.forEach(
                (text, number) -> terms.add(new Term(text, read(number).total)));
        return terms;
    }

    /** How many terms there are. */
    public long size() throws IOException {
        return dictionary.size();
    }

    public int height() throws IOException {
        return dictionary.height();
    }

    /** The nodes of the dictionary that a search for the term reads, from the root to a leaf. */
    public List<TreeNode> pathTo(String term) throws IOException {
        return dictionary.pathTo(term);
    }

    /**
     * @throws IOException if the dictionary is damaged, or a term counts its records wrong
     */
    public void check() throws IOException {
        dictionary.check();
        for (Term term : terms()) {
            List<Posting> found = find(term.text);
            long distinct = found.stream().mapToInt(Posting::id).distinct().count();
            if (found.size() != term.records || distinct != term.records) {
                throw new IOException("Damaged list of the term " + term.text);
            }
        }
    }

    private boolean replace(Block head, Posting posting) throws IOException {
        for (Block block = head; block != null; block = next(block)) {
            for (int i = 0; i < block.postings.size(); i++) {
                if (block.postings.get(i).id == posting.id) {
                    block.postings.set(i, posting);
                    write(block);
                    return true;
                }
            }
        }
        return false;
    }

    private Block next(Block block) throws IOException {
        return block.next == NONE ? null : read(block.next);
    }

    private Block newBlock() throws IOException {
        Block free = read(FREE_LIST);
        if (free.next == NONE) {
            Block added = new Block(Math.toIntExact(blocks.length() / blockSize));
            write(added);
            return added;
        }
        Block reused = new Block(free.next);
        free.next = read(reused.number).next;
        write(free);
        return reused;
    }

    /** Puts every block of a term in the free list. */
    private void release(Block head) throws IOException {
        Block free = read(FREE_LIST);
        Block last = head.last == head.number ? head : read(head.last);
        last.next = free.next;
        write(last);
        free.next = head.number;
        write(free);
    }

    private Block read(int number) throws IOException {
        ByteBuffer bytes = ByteBuffer.wrap(blocks.read((long) number * blockSize, blockSize));
        Block block = new Block(number);
        int count = bytes.getInt();
        block.next = bytes.getInt();
        block.last = bytes.getInt();
        block.total = bytes.getInt();
        block.highest = bytes.getInt();
        bytes.position(HEADER_SIZE);
        for (int i = 0; i < count; i++) {
            block.postings.add(new Posting(bytes.getInt(), bytes.getInt()));
        }
        return block;
    }

    private void write(Block block) throws IOException {
        ByteBuffer bytes = ByteBuffer.allocate(blockSize);
        bytes.putInt(block.postings.size())
                .putInt(block.next)
                .putInt(block.last)
                .putInt(block.total)
                .putInt(block.highest)
                .position(HEADER_SIZE);
        for (Posting posting : block.postings) {
            bytes.putInt(posting.id).putInt(posting.weight);
        }
        blocks.write((long) block.number * blockSize, bytes.array());
    }

    private static final class Block {
        private final int number;
        private final List<Posting> postings = new ArrayList<>();
        private int next = NONE;

        // Only used in the first block of a term.
        private int last = NONE;
        private int total;
        private int highest;

        private Block(int number) {
            this.number = number;
        }

        private void count(int change, int id) {
            total += change;
            highest = Math.max(highest, id);
        }
    }
}
