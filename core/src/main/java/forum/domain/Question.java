package forum.domain;

import java.time.Instant;
import java.util.List;

/**
 * An archived question is kept, but searches no longer find it.
 *
 * @param acceptedAnswerId the answer that solved it, or 0
 * @param answerCount how many answers are not archived
 */
public record Question(
        int id,
        int authorId,
        Instant createdAt,
        int score,
        String text,
        List<String> keywords,
        boolean active,
        int acceptedAnswerId,
        int answerCount) {

    public Question {
        keywords = List.copyOf(keywords);
    }

    /** A question that was not saved yet. */
    public static Question draft(
            int authorId, Instant createdAt, String text, List<String> keywords) {
        return new Question(0, authorId, createdAt, 0, text, keywords, true, 0, 0);
    }

    /** The first line of the text. */
    public String title() {
        return text.lines().findFirst().orElse("");
    }

    /** The text after the title, which may be empty. */
    public String details() {
        return text.substring(title().length()).strip();
    }

    public Target target() {
        return new Target(Target.Type.QUESTION, id);
    }

    public Question withId(int newId) {
        return new Question(
                newId, authorId, createdAt, score, text, keywords, active, acceptedAnswerId,
                answerCount);
    }

    public Question edited(String newText, List<String> newKeywords) {
        return new Question(
                id, authorId, createdAt, score, newText, newKeywords, active, acceptedAnswerId,
                answerCount);
    }

    public Question archived() {
        return new Question(
                id, authorId, createdAt, score, text, keywords, false, acceptedAnswerId,
                answerCount);
    }

    public Question withScore(int newScore) {
        return new Question(
                id, authorId, createdAt, newScore, text, keywords, active, acceptedAnswerId,
                answerCount);
    }

    /**
     * @param answerId the answer that solved it, or 0 for none
     */
    public Question withAccepted(int answerId) {
        return new Question(
                id, authorId, createdAt, score, text, keywords, active, answerId, answerCount);
    }

    public Question withAnswerCount(int count) {
        return new Question(
                id, authorId, createdAt, score, text, keywords, active, acceptedAnswerId, count);
    }
}
