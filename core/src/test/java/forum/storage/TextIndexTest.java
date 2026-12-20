package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import forum.storage.TextIndex.Hit;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TextIndexTest {

    private Store store;
    private TextIndex index;

    @BeforeEach
    void open() throws IOException {
        store = new Store(Disk.memory());
        index = store.write(() -> new TextIndex(store, "text"));
    }

    @AfterEach
    void close() throws IOException {
        store.close();
    }

    private void update(int id, Map<String, Integer> before, Map<String, Integer> after)
            throws IOException {
        store.write(
                () -> {
                    index.update(id, before, after);
                    return null;
                });
    }

    private List<Integer> search(String... terms) throws IOException {
        return index.search(List.of(terms)).stream().map(Hit::id).toList();
    }

    @Test
    void rareTermsRepetitionAndShortRecordsCountMore() throws IOException {
        update(1, Map.of(), Map.of("java", 1, "lista", 1, "outro", 8));
        update(2, Map.of(), Map.of("java", 3, "lista", 1, "outro", 6));
        update(3, Map.of(), Map.of("java", 1, "lista", 1));
        update(4, Map.of(), Map.of("java", 1, "comparator", 1, "outro", 8));

        assertEquals(List.of(2, 1), search("java").stream().filter(id -> id < 3).toList());
        assertEquals(List.of(3, 1), search("lista").stream().filter(id -> id != 2).toList());
        assertEquals(4, search("java", "comparator").get(0));
        assertEquals(List.of(), search("python"));
    }

    /** The value that the formula gives, worked out by hand. */
    @Test
    void scoresWithBm25() throws IOException {
        update(1, Map.of(), Map.of("a", 2, "b", 2));
        update(2, Map.of(), Map.of("b", 2));

        // 2 records, 1 with "a", average length 3, length of the record 4.
        double rarity = Math.log(1 + (2 - 1 + 0.5) / (1 + 0.5));
        double expected = rarity * 2 * 2.2 / (2 + 1.2 * (0.25 + 0.75 * 4 / 3));
        assertEquals(expected, index.search(List.of("a", "a")).get(0).score(), 1e-12);
    }

    @Test
    void followsTheChangesOfEachRecord() throws IOException {
        Random random = new Random(5);
        Map<Integer, Map<String, Integer>> expected = new HashMap<>();
        for (int step = 0; step < 1_500; step++) {
            int id = 1 + random.nextInt(40);
            Map<String, Integer> terms = new HashMap<>();
            for (int i = random.nextInt(6); i > 0; i--) {
                terms.put("t" + random.nextInt(15), 1 + random.nextInt(4));
            }
            update(id, expected.getOrDefault(id, Map.of()), terms);
            expected.put(id, terms);
        }
        expected.values().removeIf(Map::isEmpty);
        index.check(expected);

        expected.values().iterator().next().put("other", 1);
        assertThrows(IOException.class, () -> index.check(expected));
    }
}
