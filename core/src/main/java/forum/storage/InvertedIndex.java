package forum.storage;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalInt;

/**
 * An inverted index: from each term to the ids of the records that contain it.
 *
 * <p>The dictionary is a B+ tree from the term to the number of its first block. Blocks hold a fixed
 * number of ids and link to the next block of the same term.
 */
public final class InvertedIndex implements Closeable {

    /** Longest term, in UTF-8 bytes. */
    public static final int MAX_TERM_BYTES = 60;

    private static final int NONE = -1;
    private static final int TERMS_PER_PAGE = 32;

    private final BPlusTree<String> dictionary;
    private final RandomAccessFile blocks;
    private final int blockCapacity;
    private final int blockSize;

    public InvertedIndex(Path dictionaryPath, Path blocksPath, int blockCapacity) throws IOException {
        this.dictionary =
                new BPlusTree<>(dictionaryPath, KeyType.text(MAX_TERM_BYTES), TERMS_PER_PAGE);
        this.blocks = new RandomAccessFile(blocksPath.toFile(), "rw");
        this.blockCapacity = blockCapacity;
        this.blockSize = (blockCapacity + 2) * Integer.BYTES;
    }

    /** Adds the id to the term. Adding it twice has no effect. */
    public void add(String term, int id) throws IOException {
        OptionalInt first = dictionary.findFirst(term);
        if (first.isEmpty()) {
            dictionary.add(term, append(id));
            return;
        }
        Block withSpace = null;
        Block last = null;
        for (int number = first.getAsInt(); number != NONE; number = last.next) {
            last = read(number);
            if (last.ids.contains(id)) {
                return;
            }
            if (withSpace == null && last.ids.size() < blockCapacity) {
                withSpace = last;
            }
        }
        if (withSpace != null) {
            withSpace.ids.add(id);
            write(withSpace);
        } else {
            last.next = append(id);
            write(last);
        }
    }

    public void remove(String term, int id) throws IOException {
        int number = dictionary.findFirst(term).orElse(NONE);
        while (number != NONE) {
            Block block = read(number);
            if (block.ids.remove(Integer.valueOf(id))) {
                write(block);
                return;
            }
            number = block.next;
        }
    }

    /** The ids that contain the term, in ascending order. */
    public List<Integer> find(String term) throws IOException {
        List<Integer> ids = new ArrayList<>();
        int number = dictionary.findFirst(term).orElse(NONE);
        while (number != NONE) {
            Block block = read(number);
            ids.addAll(block.ids);
            number = block.next;
        }
        Collections.sort(ids);
        return ids;
    }

    @Override
    public void close() throws IOException {
        try (dictionary) {
            blocks.close();
        }
    }

    private int append(int id) throws IOException {
        Block block = new Block(Math.toIntExact(blocks.length() / blockSize));
        block.ids.add(id);
        write(block);
        return block.number;
    }

    private Block read(int number) throws IOException {
        blocks.seek((long) number * blockSize);
        Block block = new Block(number);
        int count = blocks.readInt();
        block.next = blocks.readInt();
        for (int i = 0; i < count; i++) {
            block.ids.add(blocks.readInt());
        }
        return block;
    }

    private void write(Block block) throws IOException {
        blocks.seek((long) block.number * blockSize);
        blocks.writeInt(block.ids.size());
        blocks.writeInt(block.next);
        for (int i = 0; i < blockCapacity; i++) {
            blocks.writeInt(i < block.ids.size() ? block.ids.get(i) : 0);
        }
    }

    private static final class Block {
        private final int number;
        private final List<Integer> ids = new ArrayList<>();
        private int next = NONE;

        private Block(int number) {
            this.number = number;
        }
    }
}
