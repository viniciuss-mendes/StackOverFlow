package forum.domain;

import java.time.Instant;

public record Comment(int id, int authorId, Target target, Instant createdAt, String text) {}
