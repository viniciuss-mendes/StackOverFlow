package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BPlusTreeTest {

    @TempDir Path folder;

    private BPlusTree<Integer> open(int maxEntries) throws IOException {
        return new BPlusTree<>(folder.resolve("tree.idx"), KeyType.INT, maxEntries);
    }

    /** Small pages force splits, borrowing and merges at every level. */
    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 8})
    void behavesLikeASortedMapOfSets(int maxEntries) throws IOException {
        Random random = new Random(maxEntries);
        TreeMap<Integer, TreeSet<Integer>> expected = new TreeMap<>();
        BPlusTree<Integer> tree = open(maxEntries);

        for (int step = 0; step < 6_000; step++) {
            int key = random.nextInt(40);
            int value = random.nextInt(25);
            TreeSet<Integer> values = expected.computeIfAbsent(key, k -> new TreeSet<>());
            // Grows first, then shrinks until it is almost empty.
            if (random.nextInt(100) < (step < 3_000 ? 70 : 25)) {
                assertEquals(values.add(value), tree.add(key, value));
            } else {
                assertEquals(values.remove(value), tree.remove(key, value));
            }
            assertEquals(List.copyOf(values), tree.findAll(key));
            if (step % 1_000 == 0) {
                tree.close();
                tree = open(maxEntries);
            }
        }
        for (int key = 0; key < 40; key++) {
            assertEquals(List.copyOf(expected.getOrDefault(key, new TreeSet<>())), tree.findAll(key));
        }
        tree.close();
    }

    @Test
    void reusesThePagesOfRemovedEntries() throws IOException {
        try (BPlusTree<Integer> tree = open(4)) {
            for (int i = 0; i < 500; i++) {
                tree.add(i, i);
            }
            long size = Files.size(folder.resolve("tree.idx"));
            for (int round = 0; round < 3; round++) {
                for (int i = 0; i < 500; i++) {
                    assertTrue(tree.remove(i, i));
                }
                for (int i = 0; i < 500; i++) {
                    assertTrue(tree.add(i, i));
                }
            }
            assertEquals(size, Files.size(folder.resolve("tree.idx")));
        }
    }

    @Test
    void storesTextKeysWithAccents() throws IOException {
        Path path = folder.resolve("text.idx");
        try (BPlusTree<String> tree = new BPlusTree<>(path, KeyType.text(12), 3)) {
            for (String key : List.of("maçã", "ação", "zebra", "casa", "árvore")) {
                tree.add(key, key.length());
            }
        }
        try (BPlusTree<String> tree = new BPlusTree<>(path, KeyType.text(12), 3)) {
            assertEquals(OptionalInt.of(6), tree.findFirst("árvore"));
            assertEquals(OptionalInt.empty(), tree.findFirst("arvore"));
        }
    }

    @Test
    void rejectsKeysThatDoNotFit() throws IOException {
        try (BPlusTree<String> tree =
                new BPlusTree<>(folder.resolve("text.idx"), KeyType.text(4), 3)) {
            assertThrows(IllegalArgumentException.class, () -> tree.add("longo", 1));
            assertTrue(tree.findAll("longo").isEmpty());
            assertTrue(tree.add("bom", 1));
            assertFalse(tree.add("bom", 1));
        }
    }
}
