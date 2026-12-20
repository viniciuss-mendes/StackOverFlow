package forum.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import forum.data.ForumDatabase;
import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import forum.domain.User;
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
    private static final int CARLA = 3;
    private static final Instant NOW = Instant.parse("2026-01-02T03:04:05Z");

    @TempDir Path folder;
    private ForumDatabase database;
    private ForumService forum;

    @BeforeEach
    void open() throws IOException {
        database = new ForumDatabase(folder);
        forum = new ForumService(database, Clock.fixed(NOW, ZoneOffset.UTC));
        if (database.user(ANA).isEmpty()) {
            for (String name : List.of("Ana", "Bruno", "Carla")) {
                addUser(name);
            }
        }
    }

    private User addUser(String name) throws IOException {
        return database.write(
                () -> database.addUser(User.draft(name, name + "@example.com", "hash")));
    }

    /** Whatever each test did, the indexes and totals must match the records in the end. */
    @AfterEach
    void close() throws IOException {
        database.check();
        database.close();
    }

    private List<Question> search(String query) throws IOException {
        return forum.search(query, 0, 100).questions();
    }

    private int reputation(int user) throws IOException {
        return database.user(user).orElseThrow().reputation();
    }

    private static List<String> texts(List<Question> questions) {
        return questions.stream().map(Question::text).toList();
    }

    @Test
    void keywordsInBracketsMustAllMatchIgnoringAccentsAndCase() throws IOException {
        forum.ask(ANA, "A", "Java; Programação");
        forum.ask(ANA, "B", "java;web");
        forum.ask(BRUNO, "C", "C++;web;Estruturas de dados");

        assertEquals(List.of("B", "A"), texts(search("[JAVA]")));
        assertEquals(List.of("A"), texts(search("[programacao] [java]")));
        assertEquals(List.of("C"), texts(search("[c++]")));
        assertEquals(List.of("C"), texts(search("[estruturas de dados]")));
        assertEquals(List.of(), texts(search("[java][sql]")));
        assertEquals(
                List.of(
                        new ForumService.Keyword("java", 2),
                        new ForumService.Keyword("web", 2),
                        new ForumService.Keyword("c++", 1),
                        new ForumService.Keyword("estruturas-de-dados", 1),
                        new ForumService.Keyword("programacao", 1)),
                forum.keywords());
    }

    @Test
    void wordsFindQuestionsByRelevance() throws IOException {
        String noise = "\n\nTexto comprido sobre outro assunto, que cita coleções uma vez.";
        forum.ask(ANA, "Como ler um arquivo?" + noise, "java");
        Question title = forum.ask(ANA, "Ordenação de coleções", "java");
        Question answered = forum.ask(BRUNO, "Dúvida de iniciante", "geral");
        forum.ask(BRUNO, "Sem relação", "git");
        forum.answer(ANA, answered.id(), "Use um Comparator.");

        assertEquals(title, search("colecao").get(0));
        assertEquals(2, search("coleções").size());
        assertEquals(List.of(answered.id()), ids(search("COMPARATORS")));
        assertEquals(List.of(), search("[git] coleções"));
        assertEquals(List.of(), search("python"));
        assertThrows(ForumException.class, () -> search("de que [ ]"));
    }

    private static List<Integer> ids(List<Question> questions) {
        return questions.stream().map(Question::id).toList();
    }

    @Test
    void searchFollowsEditedAndArchivedAnswers() throws IOException {
        Question question = forum.ask(ANA, "Dúvida", "java");
        Answer answer = forum.answer(BRUNO, question.id(), "Use um Comparator.");

        forum.editAnswer(BRUNO, answer.id(), "Use um Iterator.");
        assertEquals(0, search("comparator").size());
        assertEquals(1, search("iterator").size());

        forum.archiveAnswer(BRUNO, answer.id());
        assertEquals(0, search("iterator").size());
    }

    @Test
    void searchComesInPages() throws IOException {
        for (int i = 0; i < 25; i++) {
            forum.ask(ANA, "Pergunta " + i, "java");
        }
        ForumService.Results last = forum.search("pergunta", 20, 10);
        assertEquals(25, last.total());
        assertEquals(5, last.questions().size());
        assertEquals(List.of("pergunta"), last.terms());
    }

    @Test
    void searchShowsTheBestScoreFirst() throws IOException {
        forum.ask(ANA, "A", "java");
        Question second = forum.ask(ANA, "B", "java");
        forum.ask(ANA, "C", "java");
        forum.vote(BRUNO, second.target(), 1);

        assertEquals(List.of("B", "C", "A"), texts(search("[java]")));
    }

    @Test
    void archivingAffectsOnlyTheChosenQuestion() throws IOException {
        Question first = forum.ask(ANA, "A", "java");
        Question second = forum.ask(ANA, "B", "java");
        forum.ask(ANA, "C", "java");

        forum.archiveQuestion(ANA, first.id());
        forum.archiveQuestion(ANA, second.id());

        assertEquals(List.of("C"), texts(search("java")));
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
        assertEquals(List.of(), search("web"));
        assertEquals(List.of(), search("[web]"));
        assertEquals(1, search("[sql]").size());

        forum.editQuestion(ANA, question.id(), "Curto", "");
        assertEquals(List.of("java", "sql"), forum.question(question.id()).keywords());
        assertEquals(List.of("Curto"), texts(search("[java] [sql]")));
    }

    @Test
    void aVoteCanBeChangedAndTakenBack() throws IOException {
        Question question = forum.ask(ANA, "A", "java");

        forum.vote(BRUNO, question.target(), -1);
        assertEquals(-1, forum.question(question.id()).score());
        assertEquals(-2, reputation(ANA));

        forum.vote(BRUNO, question.target(), 1);
        assertEquals(1, forum.question(question.id()).score());
        assertEquals(10, reputation(ANA));
        assertEquals(1, forum.voteOf(BRUNO, question.target()));

        forum.vote(BRUNO, question.target(), 0);
        assertEquals(0, forum.question(question.id()).score());
        assertEquals(0, reputation(ANA));
        assertThrows(
                IllegalArgumentException.class, () -> forum.vote(BRUNO, question.target(), 5));
    }

    @Test
    void nobodyVotesOnTheirOwnPosts() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        assertThrows(ForumException.class, () -> forum.vote(ANA, question.target(), 1));
        assertEquals(0, forum.question(question.id()).score());
    }

    @Test
    void whoAskedAcceptsOneAnswer() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        Answer first = forum.answer(BRUNO, question.id(), "R1");
        Answer second = forum.answer(CARLA, question.id(), "R2");
        Answer own = forum.answer(ANA, question.id(), "R3");
        assertThrows(ForumException.class, () -> forum.accept(BRUNO, first.id()));

        forum.accept(ANA, first.id());
        assertEquals(15, reputation(BRUNO));
        forum.vote(BRUNO, second.target(), 1);
        assertEquals(first.id(), forum.answersTo(question.id()).get(0).id());

        forum.accept(ANA, second.id());
        assertEquals(second.id(), forum.question(question.id()).acceptedAnswerId());
        assertEquals(0, reputation(BRUNO));
        assertEquals(25, reputation(CARLA));

        // Accepting your own answer is fine, but worth nothing.
        forum.accept(ANA, own.id());
        assertEquals(0, reputation(ANA));
        assertEquals(10, reputation(CARLA));

        forum.accept(ANA, own.id());
        assertEquals(0, forum.question(question.id()).acceptedAnswerId());

        forum.accept(ANA, second.id());
        forum.archiveAnswer(CARLA, second.id());
        assertEquals(0, forum.question(question.id()).acceptedAnswerId());
        assertEquals(10, reputation(CARLA));
    }

    @Test
    void anArchivedQuestionClosesItsAnswersToo() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        Answer answer = forum.answer(BRUNO, question.id(), "R");
        assertEquals(1, forum.answersBy(BRUNO).size());
        forum.archiveQuestion(ANA, question.id());

        assertEquals(List.of(), forum.answersBy(BRUNO));
        assertThrows(ForumException.class, () -> forum.vote(CARLA, answer.target(), 1));
        assertThrows(ForumException.class, () -> forum.comment(CARLA, answer.target(), "Oi"));
        assertThrows(ForumException.class, () -> forum.editAnswer(BRUNO, answer.id(), "X"));
    }

    @Test
    void eachPersonVotesOnce() throws IOException {
        Question question = forum.ask(ANA, "A", "java");
        // Same id as the question, so the two votes must not be confused.
        Answer answer = forum.answer(BRUNO, question.id(), "R");
        assertEquals(question.id(), answer.id());

        forum.vote(BRUNO, question.target(), 1);
        forum.vote(BRUNO, question.target(), 1);
        forum.vote(CARLA, question.target(), 1);
        forum.vote(ANA, answer.target(), -1);

        assertEquals(2, forum.question(question.id()).score());
        assertEquals(-1, forum.answersTo(question.id()).get(0).score());
        assertEquals(0, forum.voteOf(CARLA, answer.target()));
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
        assertThrows(ForumException.class, () -> forum.ask(ANA, "x".repeat(151) + "\nB", "java"));
    }

    @Test
    void latestSkipsArchivedQuestions() throws IOException {
        for (String text : List.of("A", "B", "C", "D")) {
            forum.ask(ANA, text, "java");
        }
        forum.archiveQuestion(ANA, 3);

        assertEquals(List.of("D", "B"), texts(forum.latest(Integer.MAX_VALUE, 2, false)));
        assertEquals(List.of("A"), texts(forum.latest(2, 2, false)));

        forum.answer(BRUNO, 4, "R");
        assertEquals(List.of("B", "A"), texts(forum.latest(Integer.MAX_VALUE, 2, true)));
    }

    @Test
    void keepsTheLinesOfAPost() throws IOException {
        Question question = forum.ask(ANA, " Título\r\n\r\nint x;\r\n", "java");

        assertEquals("Título\n\nint x;", question.text());
        assertEquals("Título", question.title());
        assertEquals("int x;", question.details());
    }

    @Test
    void simultaneousVotesAreAllCounted() throws Exception {
        Question question = forum.ask(ANA, "A", "java");
        List<Integer> voters = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            voters.add(addUser("U" + i).id());
        }
        ExecutorService threads = Executors.newFixedThreadPool(8);
        List<Future<?>> votes = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            // Each person votes twice, and only one of the votes counts.
            int user = voters.get(i / 2);
            votes.add(
                    threads.submit(
                            () -> {
                                forum.vote(user, question.target(), 1);
                                return null;
                            }));
        }
        for (Future<?> vote : votes) {
            vote.get();
        }
        threads.shutdown();

        assertEquals(100, forum.question(question.id()).score());
        assertEquals(1_000, reputation(ANA));
    }

    @Test
    void removesTerminalControlCodes() throws IOException {
        assertEquals("A [2Jfim", forum.ask(ANA, "A\u001b[2Jfim", "java").text());
    }

    @Test
    void keepsEverythingAfterReopening() throws IOException {
        Question question = forum.ask(ANA, "Última versão?", "java");
        forum.answer(BRUNO, question.id(), "R");
        forum.vote(BRUNO, question.target(), 1);
        database.close();
        open();

        Question loaded = search("versões").get(0);
        assertEquals("Última versão?", loaded.text());
        assertEquals(NOW, loaded.createdAt());
        assertEquals(1, loaded.score());
        assertEquals(1, forum.answersTo(loaded.id()).size());
        assertEquals(1, forum.voteOf(BRUNO, loaded.target()));
        assertEquals(10, reputation(ANA));
    }
}
