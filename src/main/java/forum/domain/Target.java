package forum.domain;

/** What a comment or a vote is about. */
public record Target(Type type, int id) {

    public enum Type {
        QUESTION,
        ANSWER
    }

    /** Text form used as an index key. */
    public String key() {
        return (type == Type.QUESTION ? "Q" : "A") + id;
    }
}
