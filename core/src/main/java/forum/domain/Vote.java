package forum.domain;

import java.time.Instant;

/**
 * @param value 1, -1, or 0 for a vote that was taken back
 */
public record Vote(int id, int userId, Target target, int value, Instant createdAt) {

    public Vote withId(int newId) {
        return new Vote(newId, userId, target, value, createdAt);
    }

    public Vote changed(int newValue, Instant when) {
        return new Vote(id, userId, target, newValue, when);
    }
}
