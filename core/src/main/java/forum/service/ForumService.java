package forum.service;

import forum.data.ForumDatabase;
import forum.data.SearchTerms;
import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Reputation;
import forum.domain.Target;
import forum.domain.User;
import forum.domain.Vote;
import forum.storage.InvertedIndex;
import forum.storage.TextIndex;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rules of the forum: who can do what, and when.
 *
 * <p>Safe for several threads, as the database runs one operation at a time. Each one is a
 * transaction: a vote, for instance, changes the vote, the score and the reputation, or none of them.
 */
public final class ForumService {

    /**
     * A page of what a search found.
     *
     * @param terms the terms searched for, in the form of {@link SearchTerms}
     * @param total how many questions there are in all pages
     */
    public record Results(List<Question> questions, List<String> terms, int total) {}

    /** A keyword and how many active questions have it. */
    public record Keyword(String name, int questions) {}

    private static final Pattern KEYWORD_FILTER = Pattern.compile("\\[([^\\[\\]]+)\\]");

    private final ForumDatabase database;
    private final Clock clock;

    public ForumService(ForumDatabase database, Clock clock) {
        this.database = database;
        this.clock = clock;
    }

    public Question ask(int userId, String text, String keywords) throws IOException {
        Question draft =
                Question.draft(userId, now(), Texts.question(text), Texts.keywords(keywords));
        return database.write(() -> database.addQuestion(draft));
    }

    /** Changes a question. Empty keywords keep the current ones. */
    public Question editQuestion(int userId, int questionId, String text, String keywords)
            throws IOException {
        return database.write(
                () -> {
                    Question question = ownQuestion(userId, questionId);
                    Question edited =
                            question.edited(
                                    Texts.question(text),
                                    keywords.isBlank()
                                            ? question.keywords()
                                            : Texts.keywords(keywords));
                    database.updateQuestion(edited);
                    return edited;
                });
    }

    public void archiveQuestion(int userId, int questionId) throws IOException {
        database.write(
                () -> {
                    database.updateQuestion(ownQuestion(userId, questionId).archived());
                    return null;
                });
    }

    /** Every question of the user, archived ones included, oldest first. */
    public List<Question> questionsBy(int userId) throws IOException {
        return database.read(() -> database.questionsByAuthor(userId));
    }

    public Question question(int questionId) throws IOException {
        return database.read(
                () ->
                        database.question(questionId)
                                .filter(Question::active)
                                .orElseThrow(
                                        () ->
                                                new ForumException(
                                                        "Esta pergunta não está mais disponível.")));
    }

    /**
     * Up to {@code limit} active questions, newest first.
     *
     * @param before only questions with a lower id, which is how to ask for the next page
     */
    public List<Question> latest(int before, int limit, boolean onlyUnanswered)
            throws IOException {
        return database.read(
                () ->
                        database.latestQuestions(
                                before, limit, q -> !onlyUnanswered || q.answerCount() == 0));
    }

    /**
     * Searches the questions and their answers. Words rank the results by relevance. A keyword between
     * brackets, as in {@code [java] ordenar lista}, keeps only the questions that have it. Without
     * words, the best score comes first.
     */
    public Results search(String query, int offset, int limit) throws IOException {
        List<String> keywords = new ArrayList<>();
        Matcher filters = KEYWORD_FILTER.matcher(query);
        while (filters.find()) {
            keywords.addAll(Texts.keywords(filters.group(1)));
        }
        List<String> terms = SearchTerms.of(filters.replaceAll(" "));
        if (terms.isEmpty() && keywords.isEmpty()) {
            throw new ForumException("Escreva pelo menos uma palavra para buscar.");
        }
        return database.read(
                () -> {
                    Set<Integer> allowed = null;
                    for (String keyword : keywords) {
                        List<Integer> matches = database.questionIdsByKeyword(keyword);
                        if (allowed == null) {
                            allowed = new HashSet<>(matches);
                        } else {
                            allowed.retainAll(matches);
                        }
                    }
                    List<Integer> ids =
                            terms.isEmpty()
                                    ? bestScoreFirst(allowed)
                                    : byRelevance(terms, allowed);
                    List<Question> page = new ArrayList<>();
                    for (int id : ids.stream().skip(offset).limit(limit).toList()) {
                        page.add(question(id));
                    }
                    return new Results(page, terms, ids.size());
                });
    }

    /** Every keyword in use, the most common first. */
    public List<Keyword> keywords() throws IOException {
        return database.read(database::keywords).stream()
                .sorted(
                        Comparator.comparingInt(InvertedIndex.Term::records)
                                .reversed()
                                .thenComparing(InvertedIndex.Term::text))
                .map(term -> new Keyword(term.text(), term.records()))
                .toList();
    }

    public Answer answer(int userId, int questionId, String text) throws IOException {
        Answer draft =
                Answer.draft(
                        userId, questionId, now(), Texts.post(text, "A resposta está vazia."));
        return database.write(
                () -> {
                    question(questionId);
                    return database.addAnswer(draft);
                });
    }

    public Answer editAnswer(int userId, int answerId, String text) throws IOException {
        String clean = Texts.post(text, "A resposta está vazia.");
        return database.write(
                () -> {
                    Answer edited = ownAnswer(userId, answerId).edited(clean);
                    database.updateAnswer(edited);
                    return edited;
                });
    }

    /** An answer that is archived is no longer the accepted one. */
    public void archiveAnswer(int userId, int answerId) throws IOException {
        database.write(
                () -> {
                    Answer answer = ownAnswer(userId, answerId);
                    Question question = question(answer.questionId());
                    if (question.acceptedAnswerId() == answerId) {
                        setAccepted(question, Optional.empty());
                    }
                    database.updateAnswer(answer.archived());
                    return null;
                });
    }

    /** Marks the answer as the one that solved the question, or takes the mark back. */
    public void accept(int userId, int answerId) throws IOException {
        database.write(
                () -> {
                    Answer answer = activeAnswer(answerId);
                    Question question = question(answer.questionId());
                    if (question.authorId() != userId) {
                        throw new ForumException("Só quem perguntou pode aceitar uma resposta.");
                    }
                    boolean accepted = question.acceptedAnswerId() == answerId;
                    setAccepted(question, accepted ? Optional.empty() : Optional.of(answer));
                    return null;
                });
    }

    /** Active answers to the question: the accepted one, and then the best score first. */
    public List<Answer> answersTo(int questionId) throws IOException {
        return database.read(
                () -> {
                    int accepted =
                            database.question(questionId).map(Question::acceptedAnswerId).orElse(0);
                    return database.answersByQuestion(questionId).stream()
                            .filter(Answer::active)
                            .sorted(
                                    Comparator.comparing((Answer a) -> a.id() != accepted)
                                            .thenComparing(
                                                    Comparator.comparingInt(Answer::score)
                                                            .reversed()))
                            .toList();
                });
    }

    /** Active answers of the user to questions that are active too, newest first. */
    public List<Answer> answersBy(int userId) throws IOException {
        return database.read(
                () -> {
                    List<Answer> found = new ArrayList<>();
                    for (Answer answer : database.answersByAuthor(userId)) {
                        if (answer.active()
                                && database.question(answer.questionId())
                                        .filter(Question::active)
                                        .isPresent()) {
                            found.add(0, answer);
                        }
                    }
                    return found;
                });
    }

    public Comment comment(int userId, Target target, String text) throws IOException {
        String clean = Texts.post(text, "O comentário está vazio.");
        return database.write(
                () -> {
                    authorOf(target);
                    return database.addComment(new Comment(0, userId, target, now(), clean));
                });
    }

    public List<Comment> commentsOn(Target target) throws IOException {
        return database.read(() -> database.commentsOn(target));
    }

    /** The vote of the user: 1, -1, or 0 for none. */
    public int voteOf(int userId, Target target) throws IOException {
        return database.read(() -> database.vote(userId, target).map(Vote::value).orElse(0));
    }

    /**
     * Sets the vote of the user, which replaces any previous one. Nobody votes on their own posts.
     *
     * @param value 1, -1, or 0 to take the vote back
     */
    public void vote(int userId, Target target, int value) throws IOException {
        if (value < -1 || value > 1) {
            throw new IllegalArgumentException("Not a vote: " + value);
        }
        database.write(
                () -> {
                    int authorId = authorOf(target);
                    if (authorId == userId) {
                        throw new ForumException("Não dá para votar no que você escreveu.");
                    }
                    Optional<Vote> previous = database.vote(userId, target);
                    int before = previous.map(Vote::value).orElse(0);
                    if (before == value) {
                        return null;
                    }
                    if (previous.isPresent()) {
                        database.updateVote(previous.get().changed(value, now()));
                    } else {
                        database.addVote(new Vote(0, userId, target, value, now()));
                    }
                    addScore(target, value - before);
                    addReputation(
                            authorId, Reputation.ofVote(value) - Reputation.ofVote(before));
                    return null;
                });
    }

    private Instant now() {
        return clock.instant();
    }

    private List<Integer> bestScoreFirst(Set<Integer> ids) throws IOException {
        List<Question> questions = new ArrayList<>();
        for (int id : ids) {
            questions.add(question(id));
        }
        // Between equal scores, the newest first.
        questions.sort(
                Comparator.comparingInt(Question::score)
                        .thenComparingInt(Question::id)
                        .reversed());
        return questions.stream().map(Question::id).toList();
    }

    /**
     * @param allowed the only ids to keep, or null for all
     */
    private List<Integer> byRelevance(List<String> terms, Set<Integer> allowed)
            throws IOException {
        return database.searchText(terms).stream()
                .map(TextIndex.Hit::id)
                .filter(id -> allowed == null || allowed.contains(id))
                .toList();
    }

    private void addScore(Target target, int change) throws IOException {
        if (target.type() == Target.Type.QUESTION) {
            Question question = question(target.id());
            database.updateQuestion(question.withScore(question.score() + change));
        } else {
            Answer answer = activeAnswer(target.id());
            database.updateAnswer(answer.withScore(answer.score() + change));
        }
    }

    private void addReputation(int userId, int change) throws IOException {
        User user = database.user(userId).orElseThrow();
        database.updateUser(user.withReputation(user.reputation() + change));
    }

    private void setAccepted(Question question, Optional<Answer> answer) throws IOException {
        if (question.acceptedAnswerId() != 0) {
            Answer previous = database.answer(question.acceptedAnswerId()).orElseThrow();
            addReputation(previous.authorId(), -Reputation.ofAccepted(question, previous));
        }
        if (answer.isPresent()) {
            addReputation(
                    answer.get().authorId(), Reputation.ofAccepted(question, answer.get()));
        }
        database.updateQuestion(question.withAccepted(answer.map(Answer::id).orElse(0)));
    }

    /** Also refuses a target that was archived, or that never existed. */
    private int authorOf(Target target) throws IOException {
        return target.type() == Target.Type.QUESTION
                ? question(target.id()).authorId()
                : activeAnswer(target.id()).authorId();
    }

    private Answer activeAnswer(int answerId) throws IOException {
        Answer answer =
                database.answer(answerId)
                        .filter(Answer::active)
                        .orElseThrow(
                                () ->
                                        new ForumException(
                                                "Esta resposta não está mais disponível."));
        question(answer.questionId());
        return answer;
    }

    private Question ownQuestion(int userId, int questionId) throws IOException {
        Question question = question(questionId);
        requireAuthor(userId, question.authorId());
        return question;
    }

    private Answer ownAnswer(int userId, int answerId) throws IOException {
        Answer answer = activeAnswer(answerId);
        requireAuthor(userId, answer.authorId());
        return answer;
    }

    private static void requireAuthor(int userId, int authorId) {
        if (userId != authorId) {
            throw new ForumException("Só quem escreveu pode alterar.");
        }
    }
}
