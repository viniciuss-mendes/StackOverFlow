package forum.domain;

import java.time.Instant;

public record Vote(int id, int userId, Target target, boolean positive, Instant createdAt) {}
