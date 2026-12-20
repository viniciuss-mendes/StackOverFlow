package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InvertedIndexTest {

    @TempDir Path folder;

    private InvertedIndex open() throws IOException {
        return new InvertedIndex(folder.resolve("terms.idx"), folder.resolve("blocks.idx"), 4);
    }

    @Test
    void keepsTheIdsOfEachTermApart() throws IOException {
        try (InvertedIndex index = open()) {
            for (int id = 1; id <= 10; id++) {
                index.add("java", id);
                index.add("java", id);
                if (id % 2 == 0) {
                    index.add("sql", id);
                }
            }
        }
        try (InvertedIndex index = open()) {
            assertEquals(IntStream.rangeClosed(1, 10).boxed().toList(), index.find("java"));
            assertEquals(List.of(2, 4, 6, 8, 10), index.find("sql"));
            assertEquals(List.of(), index.find("jav"));
        }
    }

    @Test
    void behavesLikeASetAfterManyChanges() throws IOException {
        Random random = new Random(3);
        TreeSet<Integer> expected = new TreeSet<>();
        try (InvertedIndex index = open()) {
            for (int step = 0; step < 2_000; step++) {
                int id = random.nextInt(60);
                if (random.nextBoolean()) {
                    expected.add(id);
                    index.add("java", id);
                } else {
                    expected.remove(id);
                    index.remove("java", id);
                }
                assertEquals(List.copyOf(expected), index.find("java"));
            }
        }
    }
}
