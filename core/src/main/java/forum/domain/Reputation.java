package forum.domain;

/** How many points an author gets for what others think of their posts. */
public final class Reputation {

    /** For an answer accepted by someone else. */
    public static final int ACCEPTED = 15;

    private static final int UP = 10;
    private static final int DOWN = -2;

    private Reputation() {}

    /**
     * @param vote 1, -1 or 0
     */
    public static int ofVote(int vote) {
        return vote > 0 ? UP : vote < 0 ? DOWN : 0;
    }

    /** What the author of the answer gets when the author of the question accepts it. */
    public static int ofAccepted(Question question, Answer answer) {
        return question.authorId() == answer.authorId() ? 0 : ACCEPTED;
    }
}
