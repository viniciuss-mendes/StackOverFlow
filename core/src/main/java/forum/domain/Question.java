package forum.domain;

import java.time.Instant;
import java.util.List;

/** An archived question is kept, but searches no longer find it. */
public record Question(
        int id,
        int authorId,
        Instant createdAt,
        int score,
        String text,
        List<String> keywords,
        boolean active) {

    public Question {
        keywords = List.copyOf(keywords);
    }

    /** The first line of the text, for lists. */
    public String summary() {
        return text.lines().findFirst().orElse("");
    }

    public Target target() {
        return new Target(Target.Type.QUESTION, id);
    }

    public Question edited(String newText, List<String> newKeywords) {
        return new Question(id, authorId, createdAt, score, newText, newKeywords, active);
    }

    public Question archived() {
        return new Question(id, authorId, createdAt, score, text, keywords, false);
    }

    public Question voted(int change) {
        return new Question(id, authorId, createdAt, score + change, text, keywords, active);
    }
}
