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

    /** The first line of the text, for lists. */
    public String summary() {
        return text.lines().findFirst().orElse("");
    }

    public Target target() {
        return new Target(Target.Type.ANSWER, id);
    }

    public Answer edited(String newText) {
        return new Answer(id, authorId, questionId, createdAt, score, newText, active);
    }

    public Answer archived() {
        return new Answer(id, authorId, questionId, createdAt, score, text, false);
    }

    public Answer voted(int change) {
        return new Answer(id, authorId, questionId, createdAt, score + change, text, active);
    }
}
