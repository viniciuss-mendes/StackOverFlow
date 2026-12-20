package forum.service;

/** A request that the forum refuses. The message is in Portuguese, ready to show to the user. */
public final class ForumException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ForumException(String message) {
        super(message);
    }
}
