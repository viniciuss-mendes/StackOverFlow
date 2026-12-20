package forum.domain;

import java.time.Instant;

public record Comment(int id, int authorId, Target target, Instant createdAt, String text) {

    public Comment withId(int newId) {
        return new Comment(newId, authorId, target, createdAt, text);
    }
}
