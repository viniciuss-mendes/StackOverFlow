package forum.domain;

/**
 * @param reputation what the votes and the accepted answers add up to, as in {@link Reputation}
 */
public record User(int id, String name, String email, String passwordHash, int reputation) {

    /** An account that was not saved yet. */
    public static User draft(String name, String email, String passwordHash) {
        return new User(0, name, email, passwordHash, 0);
    }

    public User withId(int newId) {
        return new User(newId, name, email, passwordHash, reputation);
    }

    public User withPasswordHash(String newHash) {
        return new User(id, name, email, newHash, reputation);
    }

    public User withReputation(int newReputation) {
        return new User(id, name, email, passwordHash, newReputation);
    }

    /** Leaves the hash out, so it never ends up in a message or a log. */
    @Override
    public String toString() {
        return "User[id=" + id + ", name=" + name + "]";
    }
}
