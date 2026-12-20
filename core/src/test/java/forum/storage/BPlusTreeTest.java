package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BPlusTreeTest {

    private final Disk disk = Disk.memory();
    private Store store;

    @BeforeEach
    void open() throws IOException {
        store = new Store(disk);
    }

    @AfterEach
    void close() throws IOException {
        store.close();
    }

    private <K extends Comparable<K>> BPlusTree<K> tree(KeyType<K> keys, int maxEntries)
            throws IOException {
        return store.write(() -> new BPlusTree<>(store.file("tree.idx"), keys, maxEntries));
    }

    /** Small pages force splits, borrowing and merges at every level. */
    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 8})
    void behavesLikeASortedMapOfSets(int maxEntries) throws IOException {
        Random random = new Random(maxEntries);
        TreeMap<Integer, TreeSet<Integer>> expected = new TreeMap<>();
        BPlusTree<Integer> tree = tree(KeyType.INT, maxEntries);

        for (int i = 0; i < 6_000; i++) {
            int step = i;
            BPlusTree<Integer> current = tree;
            int key = random.nextInt(40);
            int value = random.nextInt(25);
            TreeSet<Integer> values = expected.computeIfAbsent(key, k -> new TreeSet<>());
            // Grows first, then shrinks until it is almost empty.
            if (random.nextInt(100) < (step < 3_000 ? 70 : 25)) {
                assertEquals(values.add(value), store.write(() -> current.add(key, value)));
            } else {
                assertEquals(
                        values.remove(value), store.write(() -> current.remove(key, value)));
            }
            assertEquals(List.copyOf(values), tree.findAll(key));
            if (step % 100 == 0) {
                tree.check();
                long pairs = expected.values().stream().mapToLong(TreeSet::size).sum();
                assertEquals(pairs, tree.size());
            }
            if (step % 1_000 == 0) {
                close();
                open();
                tree = tree(KeyType.INT, maxEntries);
            }
        }
        for (int key = 0; key < 40; key++) {
            assertEquals(List.copyOf(expected.getOrDefault(key, new TreeSet<>())), tree.findAll(key));
        }
    }

    @Test
    void reusesThePagesOfRemovedEntries() throws IOException {
        BPlusTree<Integer> tree = tree(KeyType.INT, 4);
        fill(tree, 500);
        long size = store.file("tree.idx").length();
        for (int round = 0; round < 3; round++) {
            store.write(
                    () -> {
                        for (int i = 0; i < 500; i++) {
                            assertTrue(tree.remove(i, i));
                        }
                        return null;
                    });
            assertEquals(1, tree.nodes().size());
            fill(tree, 500);
        }
        assertEquals(size, store.file("tree.idx").length());
    }

    private void fill(BPlusTree<Integer> tree, int count) throws IOException {
        store.write(
                () -> {
                    for (int i = 0; i < count; i++) {
                        assertTrue(tree.add(i, i));
                    }
                    return null;
                });
    }

    @Test
    void storesTextKeysWithAccents() throws IOException {
        BPlusTree<String> tree = tree(KeyType.text(12), 3);
        for (String key : List.of("maçã", "ação", "zebra", "casa", "árvore")) {
            store.write(() -> tree.add(key, key.length()));
        }
        close();
        open();
        BPlusTree<String> reopened = tree(KeyType.text(12), 3);
        assertEquals(OptionalInt.of(6), reopened.findFirst("árvore"));
        assertEquals(OptionalInt.empty(), reopened.findFirst("arvore"));
        List<String> keys = new ArrayList<>();
        reopened.forEach((key, value) -> keys.add(key));
        assertEquals(List.of("ação", "casa", "maçã", "zebra", "árvore"), keys);
    }

    @Test
    void rejectsKeysThatDoNotFit() throws IOException {
        BPlusTree<String> tree = tree(KeyType.text(4), 3);
        assertThrows(
                IllegalArgumentException.class, () -> store.write(() -> tree.add("longo", 1)));
        assertTrue(tree.findAll("longo").isEmpty());
        assertTrue(store.write(() -> tree.add("bom", 1)));
        assertFalse(store.write(() -> tree.add("bom", 1)));
        tree.check();
    }

    @Test
    void aSearchVisitsOneNodePerLevel() throws IOException {
        BPlusTree<Integer> tree =
                store.write(() -> new BPlusTree<>(store.file("wide.idx"), KeyType.INT));
        fill(tree, 100_000);

        assertEquals(3, tree.height());
        List<TreeNode> path = tree.pathTo(77_777);
        assertEquals(3, path.size());
        assertTrue(path.get(0).children().contains(path.get(1).page()));
        assertTrue(path.get(1).children().contains(path.get(2).page()));
        assertTrue(path.get(2).keys().contains("77777"));
    }
}
