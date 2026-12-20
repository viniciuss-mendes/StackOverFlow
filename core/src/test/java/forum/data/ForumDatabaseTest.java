package forum.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import forum.domain.Question;
import forum.domain.Target;
import forum.domain.User;
import forum.service.ForumService;
import forum.storage.CrashingDisk;
import forum.storage.CrashingDisk.PowerLossException;
import forum.storage.Disk;
import forum.storage.HashLookup;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ForumDatabaseTest {

    /** Files written by version 1 of the program, with an edited and an archived question. */
    private static CrashingDisk version1(long crashAt) throws IOException, URISyntaxException {
        CrashingDisk disk = new CrashingDisk();
        Path folder = Path.of(ForumDatabaseTest.class.getResource("/version-1/users.db").toURI());
        try (var files = Files.list(folder.getParent())) {
            for (Path file : files.toList()) {
                byte[] bytes = Files.readAllBytes(file);
                Disk.RawFile raw = disk.open(file.getFileName().toString());
                raw.write(0, bytes, bytes.length);
                raw.force();
            }
        }
        return disk.afterPowerLoss(new Random(), crashAt);
    }

    private static void checkVersion1(ForumDatabase database) throws IOException {
        database.check();
        ForumService forum = new ForumService(database, Clock.systemUTC());
        Question question = forum.question(1);
        assertEquals("Como ordenar uma lista de objetos?", question.title());
        assertEquals(List.of("java", "colecoes"), question.keywords());
        assertEquals(1, question.score());
        assertEquals(1, question.answerCount());
        assertEquals(1, forum.search("comparator", 0, 10).total());
        assertEquals(2, forum.answersTo(1).get(0).score());
        assertEquals(20, database.user(2).orElseThrow().reputation());
        assertEquals(-2, database.user(3).orElseThrow().reputation());
        assertEquals(-1, forum.voteOf(2, new Target(Target.Type.ANSWER, 2)));
        assertFalse(database.question(3).orElseThrow().active());
        assertTrue(database.userByEmail("carla@example.com").isPresent());
    }

    @Test
    void opensTheFilesOfVersion1() throws Exception {
        CrashingDisk disk = version1(Long.MAX_VALUE);
        for (int i = 0; i < 2; i++) {
            try (ForumDatabase database = new ForumDatabase(disk)) {
                checkVersion1(database);
            }
        }
    }

    @Test
    void aCrashWhileConvertingVersion1LosesNothing() throws Exception {
        CrashingDisk healthy = version1(Long.MAX_VALUE);
        new ForumDatabase(healthy).close();

        Random random = new Random(2);
        for (long crashAt = 1; crashAt <= healthy.steps(); crashAt++) {
            CrashingDisk disk = version1(crashAt);
            try {
                new ForumDatabase(disk).close();
            } catch (PowerLossException e) {
                // As planned.
            }
            CrashingDisk survivor = disk.afterPowerLoss(random, Long.MAX_VALUE);
            try (ForumDatabase database = new ForumDatabase(survivor)) {
                checkVersion1(database);
            }
        }
    }

    @Test
    void checkNoticesAnIndexThatMissesARecord() throws IOException {
        try (ForumDatabase database = new ForumDatabase(Disk.memory())) {
            User ana =
                    database.write(
                            () -> database.addUser(User.draft("Ana", "ana@example.com", "hash")));
            database.check();

            database.write(
                    () -> {
                        database.updateUser(ana.withReputation(99));
                        return null;
                    });
            assertThrows(IOException.class, database::check);
        }
    }

    @Test
    void theEngineShowsTheWayToEachRecord() throws IOException {
        try (ForumDatabase database = new ForumDatabase(Disk.memory())) {
            ForumService forum = new ForumService(database, Clock.systemUTC());
            database.write(
                    () -> {
                        for (int i = 0; i < 300; i++) {
                            forum.ask(7, "Pergunta palavra" + i, "java");
                        }
                        return null;
                    });
            Engine engine = database.engine();

            Engine.Search text = engine.search(Engine.Searchable.TEXT, "Palavras42 e outras");
            assertEquals("palavras42", text.key());
            Engine.Search found = engine.search(Engine.Searchable.TEXT, "PALAVRA42");
            assertEquals(List.of(43), found.ids());
            assertEquals(2, found.path().size());
            assertTrue(found.path().get(1).keys().contains("palavra42"));
            assertEquals(
                    300, engine.search(Engine.Searchable.QUESTIONS_BY_AUTHOR, "7").ids().size());

            HashLookup lookup = engine.lookupQuestion(43);
            assertTrue(lookup.position().isPresent());
            assertEquals(43 % (1 << lookup.globalDepth()), lookup.entry());
            assertEquals(8, engine.trees().size());
        }
    }
}
