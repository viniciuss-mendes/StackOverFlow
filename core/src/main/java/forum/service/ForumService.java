package forum.service;

import forum.data.ForumDatabase;
import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import forum.domain.Vote;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The rules of the forum: who can do what, and when.
 *
 * <p>Safe for several threads, as one operation runs at a time. {@link AccountService} uses other
 * files, so the two do not need to wait for each other.
 */
public final class ForumService {

    private final ForumDatabase database;
    private final Clock clock;

    public ForumService(ForumDatabase database, Clock clock) {
        this.database = database;
        this.clock = clock;
    }

    public synchronized Question ask(int userId, String text, String keywords) throws IOException {
        return database.addQuestion(
                new Question(
                        0,
                        userId,
                        clock.instant(),
                        0,
                        Texts.post(text, "A pergunta está vazia."),
                        Texts.keywords(keywords),
                        true));
    }

    /** Changes a question. Empty keywords keep the current ones. */
    public synchronized Question editQuestion(int userId, int questionId, String text, String keywords)
            throws IOException {
        Question question = ownQuestion(userId, questionId);
        Question edited =
                question.edited(
                        Texts.post(text, "A pergunta está vazia."),
                        keywords.isBlank() ? question.keywords() : Texts.keywords(keywords));
        database.updateQuestion(edited);
        return edited;
    }

    public synchronized void archiveQuestion(int userId, int questionId) throws IOException {
        database.updateQuestion(ownQuestion(userId, questionId).archived());
    }

    /** Every question of the user, archived ones included, oldest first. */
    public synchronized List<Question> questionsBy(int userId) throws IOException {
        return database.questionsByAuthor(userId);
    }

    public synchronized Question question(int questionId) throws IOException {
        return database.question(questionId)
                .filter(Question::active)
                .orElseThrow(() -> new ForumException("Esta pergunta não está mais disponível."));
    }

    /** Up to {@code limit} active questions, newest first. */
    public synchronized List<Question> latest(int limit) throws IOException {
        return database.latestQuestions(limit);
    }

    /** Active questions that have all the keywords, best score first. */
    public synchronized List<Question> search(String keywords) throws IOException {
        List<Integer> ids = null;
        for (String keyword : Texts.keywords(keywords)) {
            List<Integer> matches = database.questionIdsByKeyword(keyword);
            if (ids == null) {
                ids = new ArrayList<>(matches);
            } else {
                ids.retainAll(matches);
            }
        }
        List<Question> found = new ArrayList<>();
        for (int id : ids) {
            found.add(question(id));
        }
        found.sort(Comparator.comparingInt(Question::score).reversed());
        return found;
    }

    public synchronized Answer answer(int userId, int questionId, String text) throws IOException {
        Question question = question(questionId);
        return database.addAnswer(
                new Answer(
                        0,
                        userId,
                        question.id(),
                        clock.instant(),
                        0,
                        Texts.post(text, "A resposta está vazia."),
                        true));
    }

    public synchronized Answer editAnswer(int userId, int answerId, String text) throws IOException {
        Answer edited =
                ownAnswer(userId, answerId)
                        .edited(Texts.post(text, "A resposta está vazia."));
        database.updateAnswer(edited);
        return edited;
    }

    public synchronized void archiveAnswer(int userId, int answerId) throws IOException {
        database.updateAnswer(ownAnswer(userId, answerId).archived());
    }

    /** Active answers to the question, best score first. */
    public synchronized List<Answer> answersTo(int questionId) throws IOException {
        return database.answersByQuestion(questionId).stream()
                .filter(Answer::active)
                .sorted(Comparator.comparingInt(Answer::score).reversed())
                .toList();
    }

    public synchronized Comment comment(int userId, Target target, String text) throws IOException {
        requireActive(target);
        return database.addComment(
                new Comment(
                        0,
                        userId,
                        target,
                        clock.instant(),
                        Texts.post(text, "O comentário está vazio.")));
    }

    public synchronized List<Comment> commentsOn(Target target) throws IOException {
        return database.commentsOn(target);
    }

    public synchronized boolean hasVoted(int userId, Target target) throws IOException {
        return database.hasVoted(userId, target);
    }

    /** Adds or takes one point. Each person votes once on each question or answer. */
    public synchronized void vote(int userId, Target target, boolean positive) throws IOException {
        requireActive(target);
        if (hasVoted(userId, target)) {
            throw new ForumException("Você já votou aqui.");
        }
        database.addVote(new Vote(0, userId, target, positive, clock.instant()));
        int change = positive ? 1 : -1;
        if (target.type() == Target.Type.QUESTION) {
            database.updateQuestion(question(target.id()).voted(change));
        } else {
            database.updateAnswer(activeAnswer(target.id()).voted(change));
        }
    }

    private void requireActive(Target target) throws IOException {
        if (target.type() == Target.Type.QUESTION) {
            question(target.id());
        } else {
            activeAnswer(target.id());
        }
    }

    private Answer activeAnswer(int answerId) throws IOException {
        return database.answer(answerId)
                .filter(Answer::active)
                .orElseThrow(() -> new ForumException("Esta resposta não está mais disponível."));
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
