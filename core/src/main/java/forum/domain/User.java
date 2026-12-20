package forum.domain;

public record User(int id, String name, String email, String passwordHash) {

    public User withPasswordHash(String newHash) {
        return new User(id, name, email, newHash);
    }

    /** Leaves the hash out, so it never ends up in a message or a log. */
    @Override
    public String toString() {
        return "User[id=" + id + ", name=" + name + "]";
    }
}
