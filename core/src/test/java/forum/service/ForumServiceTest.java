package forum.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import forum.data.ForumDatabase;
import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ForumServiceTest {

    private static final int ANA = 1;
    private static final int BRUNO = 2;
    private static final Instant NOW = Instant.parse("2026-01-02T03:04:05Z");

    @TempDir Path folder;
    private ForumDatabase database;
    private ForumService forum;

    @BeforeEach
    void open() throws IOException {
        database = new ForumDatabase(folder);
        forum = new ForumService(database, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void close() throws IOException {
        database.close();
    }

    private static List<String> texts(List<Question> questions) {
        return questions.stream().map(Question::text).toList();
    }

    @Test
    void searchNeedsEveryKeywordAndIgnoresAccentsAndCase() throws IOException {
        forum.ask(ANA, "A", "Java; Programação");
        forum.ask(ANA, "B", "java;web");
        forum.ask(BRUNO, "C", "C++;web");

        assertEquals(List.of("A", "B"), texts(forum.search("JAVA")));
        assertEquals(List.of("A"), texts(forum.search("programacao;java")));
        assertEquals(List.of("C"), texts(forum.search("c++")));
        assertEquals(List.of(), texts(forum.search("java;sql")));
    }

    @Test
    void searchShowsTheBestScoreFirst() throws IOException {
        forum.ask(ANA, "A", "java");
        Question second = forum.ask(ANA, "B", "java");
        forum.vote(BRUNO, second.target(), true);

        assertEquals(List.of("B", "A"), texts(forum.search("java")));
    }

    @Test
    void archivingAffectsOnlyTheChosenQuestion() throws IOException {
        Question first = forum.ask(ANA, "A", "java");
        Question second = forum.ask(ANA, "B", "java");
        forum.ask(ANA, "C", "java");

        forum.archiveQuestion(ANA, first.id());
        forum.archiveQuestion(ANA, second.id());

        assertEquals(List.of("C"), texts(forum.search("java")));
        assertEquals(
                List.of(false, false, true),
                forum.questionsBy(ANA).stream().map(Question::active).toList());
        assertThrows(ForumException.class, () -> forum.answer(BRUNO, first.id(), "Oi"));
        assertThrows(ForumException.class, () -> forum.archiveQuestion(ANA, first.id()));
    }

    @Test
    void editingMovesTheQuestionToItsNewKeywords() throws IOException {
        Question question = forum.ask(ANA, "A", "java;web");

        forum.editQuestion(ANA, question.id(), "Um texto bem maior que o primeiro", "java;sql");
        assertEquals(List.of(), forum.search("web"));
        assertEquals(1, forum.search("sql").size());

        forum.editQuestion(ANA, question.id(), "Curto", "");
        assertEquals(List.of("java", "sql"), forum.question(question.id()).keywords());
        assertEquals(List.of("Curto"), texts(forum.search("java;sql")));
    }

    @Test
    void aNegativeVoteTakesAPoint() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        Answer answer = forum.answer(BRUNO, question.id(), "R");

        forum.vote(BRUNO, question.target(), false);
        forum.vote(ANA, answer.target(), false);

        assertEquals(-1, forum.question(question.id()).score());
        assertEquals(-1, forum.answersTo(question.id()).get(0).score());
    }

    @Test
    void eachPersonVotesOnce() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        // Same id as the question, so the two votes must not be confused.
        Answer answer = forum.answer(BRUNO, question.id(), "R");
        assertEquals(question.id(), answer.id());

        forum.vote(BRUNO, question.target(), true);
        assertThrows(ForumException.class, () -> forum.vote(BRUNO, question.target(), false));
        forum.vote(BRUNO, answer.target(), true);
        forum.vote(ANA, question.target(), true);

        assertEquals(2, forum.question(question.id()).score());
        assertTrue(forum.hasVoted(BRUNO, answer.target()));
    }

    @Test
    void commentsStayWithTheirQuestionOrAnswer() throws IOException {
        forum.ask(ANA, "A", "java");
        Question second = forum.ask(ANA, "B", "java");
        Answer answer = forum.answer(BRUNO, second.id(), "R");

        forum.comment(ANA, answer.target(), "Na resposta");
        forum.comment(BRUNO, second.target(), "Na pergunta");

        assertEquals(
                List.of("Na resposta"),
                forum.commentsOn(answer.target()).stream().map(Comment::text).toList());
        assertEquals(
                List.of("Na pergunta"),
                forum.commentsOn(second.target()).stream().map(Comment::text).toList());
        assertEquals(NOW, forum.commentsOn(answer.target()).get(0).createdAt());
        Target missing = new Target(Target.Type.ANSWER, 99);
        assertThrows(ForumException.class, () -> forum.comment(ANA, missing, "Oi"));
    }

    @Test
    void onlyTheAuthorChangesAPost() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        Answer answer = forum.answer(BRUNO, question.id(), "R");

        assertThrows(
                ForumException.class, () -> forum.editQuestion(BRUNO, question.id(), "X", ""));
        assertThrows(ForumException.class, () -> forum.archiveQuestion(BRUNO, question.id()));
        assertThrows(ForumException.class, () -> forum.editAnswer(ANA, answer.id(), "X"));
        assertThrows(ForumException.class, () -> forum.archiveAnswer(ANA, answer.id()));
    }

    @Test
    void archivedAnswersDisappearFromTheQuestion() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        Answer first = forum.answer(BRUNO, question.id(), "R1");
        Answer second = forum.answer(BRUNO, question.id(), "R2");

        forum.archiveAnswer(BRUNO, first.id());
        forum.editAnswer(BRUNO, second.id(), "R2 com mais detalhes");

        assertEquals(
                List.of("R2 com mais detalhes"),
                forum.answersTo(question.id()).stream().map(Answer::text).toList());
    }

    @Test
    void refusesInvalidText() {
        assertThrows(ForumException.class, () -> forum.ask(ANA, "  ", "java"));
        assertThrows(ForumException.class, () -> forum.ask(ANA, "A", " ; "));
        assertThrows(ForumException.class, () -> forum.ask(ANA, "x".repeat(5_001), "java"));
        assertThrows(ForumException.class, () -> forum.ask(ANA, "A", "a".repeat(61)));
        assertThrows(ForumException.class, () -> forum.ask(ANA, "A", "1;2;3;4;5;6;7;8;9;10;11"));
    }

    @Test
    void latestSkipsArchivedQuestions() throws IOException {
        for (String text : List.of("A", "B", "C", "D")) {
            forum.ask(ANA, text, "java");
        }
        forum.archiveQuestion(ANA, 3);

        assertEquals(List.of("D", "B"), texts(forum.latest(2)));
    }

    @Test
    void keepsTheLinesOfAPost() throws IOException {
        Question question = forum.ask(ANA, " Título\r\n\r\nint x;\r\n", "java");

        assertEquals("Título\n\nint x;", question.text());
        assertEquals("Título", question.summary());
    }

    @Test
    void simultaneousVotesAreAllCounted() throws Exception {
        Question question = forum.ask(ANA, "A", "java");
        ExecutorService threads = Executors.newFixedThreadPool(8);
        List<Future<?>> votes = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            // Each person votes twice, and only one of the votes is accepted.
            int user = 100 + i / 2;
            votes.add(threads.submit(() -> tryToVote(user, question.target())));
        }
        for (Future<?> vote : votes) {
            vote.get();
        }
        threads.shutdown();

        assertEquals(100, forum.question(question.id()).score());
    }

    private Void tryToVote(int user, Target target) throws IOException {
        try {
            forum.vote(user, target, true);
        } catch (ForumException e) {
            assertEquals("Você já votou aqui.", e.getMessage());
        }
        return null;
    }

    @Test
    void removesTerminalControlCodes() throws IOException {
        assertEquals("A [2Jfim", forum.ask(ANA, "A\u001b[2Jfim", "java").text());
    }

    @Test
    void keepsEverythingAfterReopening() throws IOException {
        Question question = forum.ask(ANA, "Última versão?", "java");
        forum.answer(BRUNO, question.id(), "R");
        forum.vote(BRUNO, question.target(), true);
        database.close();
        open();

        Question loaded = forum.search("java").get(0);
        assertEquals("Última versão?", loaded.text());
        assertEquals(NOW, loaded.createdAt());
        assertEquals(1, loaded.score());
        assertEquals(1, forum.answersTo(loaded.id()).size());
        assertThrows(ForumException.class, () -> forum.vote(BRUNO, loaded.target(), true));
    }
}
