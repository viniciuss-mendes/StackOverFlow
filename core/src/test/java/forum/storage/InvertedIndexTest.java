package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import forum.storage.InvertedIndex.Posting;
import forum.storage.InvertedIndex.Term;
import java.io.IOException;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class InvertedIndexTest {

    private final Disk disk = Disk.memory();

    private static InvertedIndex open(Store store) throws IOException {
        return store.write(() -> new InvertedIndex(store, "words", 4));
    }

    @Test
    void keepsTheIdsOfEachTermApart() throws IOException {
        try (Store store = new Store(disk)) {
            InvertedIndex index = open(store);
            store.write(
                    () -> {
                        for (int id = 1; id <= 10; id++) {
                            index.add("java", id, 1);
                            index.add("java", id, 1);
                            if (id % 2 == 0) {
                                index.add("sql", id, 1);
                            }
                        }
                        index.add("gone", 1, 1);
                        index.remove("gone", 1);
                        return null;
                    });
        }
        try (Store store = new Store(disk)) {
            InvertedIndex index = open(store);
            assertEquals(IntStream.rangeClosed(1, 10).boxed().toList(), ids(index, "java"));
            assertEquals(List.of(2, 4, 6, 8, 10), ids(index, "sql"));
            assertEquals(List.of(), index.find("jav"));
            assertEquals(List.of(new Term("java", 10), new Term("sql", 5)), index.terms());
        }
    }

    private static List<Integer> ids(InvertedIndex index, String term) throws IOException {
        return index.find(term).stream().map(Posting::id).toList();
    }

    @Test
    void behavesLikeAMapAfterManyChanges() throws IOException {
        Random random = new Random(3);
        TreeMap<Integer, Integer> expected = new TreeMap<>();
        try (Store store = new Store(disk)) {
            InvertedIndex index = open(store);
            for (int step = 0; step < 3_000; step++) {
                int id = random.nextInt(60);
                int weight = 1 + random.nextInt(5);
                boolean add = random.nextBoolean();
                store.write(
                        () -> {
                            if (add) {
                                index.add("java", id, weight);
                            } else {
                                index.remove("java", id);
                            }
                            return null;
                        });
                if (add) {
                    expected.put(id, weight);
                } else {
                    expected.remove(id);
                }
                assertEquals(
                        expected.entrySet().stream()
                                .map(e -> new Posting(e.getKey(), e.getValue()))
                                .toList(),
                        index.find("java"));
            }
            index.check();
        }
    }
}
