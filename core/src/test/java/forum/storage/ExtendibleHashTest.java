package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExtendibleHashTest {

    @TempDir Path folder;

    private ExtendibleHash open() throws IOException {
        return new ExtendibleHash(folder.resolve("dir.idx"), folder.resolve("buckets.idx"), 3);
    }

    @Test
    void behavesLikeAMapAndSurvivesReopening() throws IOException {
        Random random = new Random(7);
        Map<Integer, Long> expected = new HashMap<>();
        try (ExtendibleHash hash = open()) {
            for (int step = 0; step < 4_000; step++) {
                int key = random.nextInt(1_500) - 200;
                long value = random.nextLong();
                expected.put(key, value);
                hash.put(key, value);
            }
        }
        try (ExtendibleHash hash = open()) {
            for (int key = -210; key < 1_310; key++) {
                Long value = expected.get(key);
                OptionalLong found = value == null ? OptionalLong.empty() : OptionalLong.of(value);
                assertEquals(found, hash.get(key), "key " + key);
            }
        }
    }
}
