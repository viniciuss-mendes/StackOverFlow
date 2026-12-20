package forum.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import forum.data.ForumDatabase;
import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import forum.domain.User;
import forum.storage.CrashingDisk;
import forum.storage.CrashingDisk.PowerLossException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Stops the forum in the middle of writes and looks at what is left. */
class CrashTest {

    private static final int ANA = 1;
    private static final int BRUNO = 2;

    @FunctionalInterface
    private interface Operation {
        void run(ForumDatabase database, ForumService forum) throws IOException;
    }

    private static Operation signUp(String name) {
        return (database, forum) ->
                database.write(
                        () -> database.addUser(User.draft(name, name + "@example.com", "hash")));
    }

    /** Each one changes several files: records, positions, indexes and totals. */
    private static final List<Operation> OPERATIONS =
            List.of(
                    signUp("ana"),
                    signUp("bruno"),
                    (database, forum) -> forum.ask(ANA, "Como ordenar?\n\nDetalhes", "java;lista"),
                    (database, forum) -> forum.answer(BRUNO, 1, "Use um Comparator."),
                    (database, forum) -> forum.comment(ANA, answer(1), "Obrigada!"),
                    (database, forum) -> forum.vote(ANA, answer(1), 1),
                    (database, forum) -> forum.vote(BRUNO, question(1), 1),
                    (database, forum) -> forum.accept(ANA, 1),
                    (database, forum) -> forum.vote(BRUNO, question(1), -1),
                    (database, forum) ->
                            forum.editQuestion(ANA, 1, "Como ordenar?\n\n" + "x ".repeat(3_000)
                                    .substring(0, 4_900), "java;ordenação"),
                    (database, forum) -> forum.editAnswer(BRUNO, 1, "Use outro Comparator."),
                    (database, forum) -> forum.archiveAnswer(BRUNO, 1),
                    (database, forum) -> forum.archiveQuestion(ANA, 1));

    private static Target question(int id) {
        return new Target(Target.Type.QUESTION, id);
    }

    private static Target answer(int id) {
        return new Target(Target.Type.ANSWER, id);
    }

    private static ForumService service(ForumDatabase database) {
        Instant now = Instant.parse("2026-01-02T03:04:05Z");
        return new ForumService(database, Clock.fixed(now, ZoneOffset.UTC));
    }

    /** Everything that the forum holds, as text. */
    private static String contents(ForumDatabase database) throws IOException {
        List<Object> all = new ArrayList<>();
        for (int id = 1; database.user(id).isPresent(); id++) {
            User user = database.user(id).get();
            all.add(user + " " + user.reputation());
            for (Question question : database.questionsByAuthor(id)) {
                all.add(question);
                all.add(database.commentsOn(question.target()));
                all.add(database.vote(ANA, question.target()));
                all.add(database.vote(BRUNO, question.target()));
                for (Answer answer : database.answersByQuestion(question.id())) {
                    all.add(answer);
                    all.add(database.commentsOn(answer.target()));
                    all.add(database.vote(ANA, answer.target()));
                }
            }
        }
        return all.toString();
    }

    @Test
    void everyOperationHappensCompletelyOrNotAtAll() throws IOException {
        List<String> states = new ArrayList<>();
        CrashingDisk healthy = new CrashingDisk();
        try (ForumDatabase database = new ForumDatabase(healthy)) {
            states.add(contents(database));
            for (Operation operation : OPERATIONS) {
                operation.run(database, service(database));
                states.add(contents(database));
            }
        }
        assertEquals(states.size(), states.stream().distinct().count());

        Random random = new Random(1);
        for (long crashAt = 1; crashAt <= healthy.steps(); crashAt++) {
            CrashingDisk disk = new CrashingDisk(crashAt);
            int confirmed = 0;
            try (ForumDatabase database = new ForumDatabase(disk)) {
                for (Operation operation : OPERATIONS) {
                    operation.run(database, service(database));
                    confirmed++;
                }
            } catch (PowerLossException e) {
                // As planned.
            }

            CrashingDisk survivor = disk.afterPowerLoss(random, Long.MAX_VALUE);
            try (ForumDatabase database = new ForumDatabase(survivor)) {
                database.check();
                String found = contents(database);
                boolean next =
                        confirmed < OPERATIONS.size() && found.equals(states.get(confirmed + 1));
                assertTrue(found.equals(states.get(confirmed)) || next, "step " + crashAt);
            }
        }
    }

    /** The real thing: another process, real files, and no chance to close them. */
    @Test
    void aKilledProcessLosesNothingItConfirmed(@TempDir Path folder) throws Exception {
        Process process =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                                "-cp",
                                System.getProperty("java.class.path"),
                                Writer.class.getName(),
                                folder.toString())
                        .redirectError(ProcessBuilder.Redirect.INHERIT)
                        .start();
        List<Integer> confirmed = new ArrayList<>();
        try (BufferedReader out =
                new BufferedReader(
                        new InputStreamReader(
                                process.getInputStream(), StandardCharsets.UTF_8))) {
            while (confirmed.size() < 40) {
                confirmed.add(Integer.parseInt(out.readLine()));
            }
            // Not through the process itself, which on Linux would also close what it printed.
            process.toHandle().destroyForcibly();
            process.waitFor();
            for (String line = out.readLine(); line != null; line = out.readLine()) {
                confirmed.add(Integer.parseInt(line));
            }
        }

        try (ForumDatabase database = new ForumDatabase(folder)) {
            assertTrue(database.engine().stats().recovered() > 0);
            database.check();
            for (int id : confirmed) {
                Question question = database.question(id).orElseThrow();
                List<Comment> comments = database.commentsOn(question.target());
                assertEquals("Comentário " + id, comments.get(0).text());
            }
        }
    }

    /** Asks and comments until someone kills it. Prints each id only after both were saved. */
    static final class Writer {

        private Writer() {}

        public static void main(String[] args) throws IOException {
            ForumDatabase database = new ForumDatabase(Path.of(args[0]));
            signUp("ana").run(database, service(database));
            while (true) {
                int id =
                        database.write(
                                () -> {
                                    ForumService forum = service(database);
                                    Question question = forum.ask(ANA, "Pergunta", "java");
                                    forum.comment(
                                            ANA,
                                            question.target(),
                                            "Comentário " + question.id());
                                    return question.id();
                                });
                System.out.println(id);
            }
        }
    }
}
