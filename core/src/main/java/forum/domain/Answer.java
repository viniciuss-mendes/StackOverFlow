package forum.domain;

import java.time.Instant;

public record Answer(
        int id,
        int authorId,
        int questionId,
        Instant createdAt,
        int score,
        String text,
        boolean active) {

    /** An answer that was not saved yet. */
    public static Answer draft(int authorId, int questionId, Instant createdAt, String text) {
        return new Answer(0, authorId, questionId, createdAt, 0, text, true);
    }

    /** The first line of the text, for lists. */
    public String summary() {
        return text.lines().findFirst().orElse("");
    }

    public Target target() {
        return new Target(Target.Type.ANSWER, id);
    }

    public Answer withId(int newId) {
        return new Answer(newId, authorId, questionId, createdAt, score, text, active);
    }

    public Answer edited(String newText) {
        return new Answer(id, authorId, questionId, createdAt, score, newText, active);
    }

    public Answer archived() {
        return new Answer(id, authorId, questionId, createdAt, score, text, false);
    }

    public Answer withScore(int newScore) {
        return new Answer(id, authorId, questionId, createdAt, newScore, text, active);
    }
}
