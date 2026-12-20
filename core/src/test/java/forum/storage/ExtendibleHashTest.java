package forum.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ExtendibleHashTest {

    private final Disk disk = Disk.memory();

    private static ExtendibleHash open(Store store) throws IOException {
        return store.write(() -> new ExtendibleHash(store.file("dir"), store.file("buckets"), 3));
    }

    @Test
    void behavesLikeAMapAndSurvivesReopening() throws IOException {
        Random random = new Random(7);
        Map<Integer, Long> expected = new HashMap<>();
        try (Store store = new Store(disk)) {
            ExtendibleHash hash = open(store);
            for (int step = 0; step < 4_000; step++) {
                int key = random.nextInt(1_500) - 200;
                long value = random.nextLong();
                expected.put(key, value);
                store.write(
                        () -> {
                            hash.put(key, value);
                            return null;
                        });
            }
        }
        try (Store store = new Store(disk)) {
            ExtendibleHash hash = open(store);
            for (int key = -210; key < 1_310; key++) {
                Long value = expected.get(key);
                OptionalLong found = value == null ? OptionalLong.empty() : OptionalLong.of(value);
                assertEquals(found, hash.get(key), "key " + key);
                assertEquals(found, hash.lookup(key).position(), "key " + key);
            }
        }
    }
}
