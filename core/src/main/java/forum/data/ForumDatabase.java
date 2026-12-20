package forum.data;

import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Reputation;
import forum.domain.Target;
import forum.domain.User;
import forum.domain.Vote;
import forum.storage.Disk;
import forum.storage.Index;
import forum.storage.InvertedIndex;
import forum.storage.KeyType;
import forum.storage.Repository;
import forum.storage.Store;
import forum.storage.TextIndex;
import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Predicate;

/**
 * Every record of the forum, with the indexes that find them. Keeps both in step.
 *
 * <p>Changes only happen inside {@link #write}, and all those of one call happen together or not at
 * all, even if the computer stops in the middle.
 */
public final class ForumDatabase implements Closeable {

    /** Longest email, in UTF-8 bytes. */
    public static final int MAX_EMAIL_BYTES = 120;

    /**
     * Version 1 had no transactions, no text index and no reputation. Its records can still be read, so
     * opening it only means making the indexes again.
     */
    private static final int VERSION = 2;

    private static final List<String> RECORDS =
            List.of("users", "questions", "answers", "comments", "votes");
    private static final List<String> VERSION_1_INDEXES =
            List.of(
                    "users-by-email",
                    "questions-by-author",
                    "answers-by-question",
                    "comments-by-target",
                    "votes-by-user-and-target",
                    "keywords",
                    "keyword-blocks");

    private final Closeable lock;
    private final Store store;

    private Repository<User> users;
    private Repository<Question> questions;
    private Repository<Answer> answers;
    private Repository<Comment> comments;
    private Repository<Vote> votes;
    private Index<String> usersByEmail;
    private Index<Integer> questionsByAuthor;
    private Index<Integer> answersByAuthor;
    private Index<Integer> answersByQuestion;
    private Index<String> commentsByTarget;
    private Index<String> votesByUserAndTarget;
    private InvertedIndex questionsByKeyword;
    private TextIndex questionText;

    /**
     * @throws DatabaseInUseException if another program has the folder open
     */
    public ForumDatabase(Path folder) throws IOException {
        this(lock(folder), Disk.folder(folder));
    }

    /** A database on any disk. Nothing stops two of them from using the same one. */
    public ForumDatabase(Disk disk) throws IOException {
        this(() -> {}, disk);
    }

    private ForumDatabase(Closeable lock, Disk disk) throws IOException {
        this.lock = lock;
        Store opened = null;
        try {
            opened = new Store(disk);
            this.store = opened;
            open(disk);
        } catch (IOException | RuntimeException e) {
            try (lock) {
                if (opened != null) {
                    opened.close();
                }
            } catch (IOException onClose) {
                e.addSuppressed(onClose);
            }
            throw e;
        }
    }

    private void open(Disk disk) throws IOException {
        int version = store.version();
        if (version > VERSION) {
            throw new IOException("The files were written by a newer version of the program");
        }
        if (version < VERSION) {
            // The store has not opened these yet. If this stops half way, the next start repeats it.
            for (String name : RECORDS) {
                disk.delete(name + ".directory.idx");
                disk.delete(name + ".buckets.idx");
            }
            for (String name : VERSION_1_INDEXES) {
                disk.delete(name + ".idx");
            }
        }
        store.write(
                () -> {
                    users = new Repository<>(store, "users", Codecs.USER, User::id);
                    questions =
                            new Repository<>(store, "questions", Codecs.QUESTION, Question::id);
                    answers = new Repository<>(store, "answers", Codecs.ANSWER, Answer::id);
                    comments = new Repository<>(store, "comments", Codecs.COMMENT, Comment::id);
                    votes = new Repository<>(store, "votes", Codecs.VOTE, Vote::id);
                    usersByEmail =
                            new Index<>(store, "users-by-email", KeyType.text(MAX_EMAIL_BYTES));
                    questionsByAuthor = new Index<>(store, "questions-by-author", KeyType.INT);
                    answersByAuthor = new Index<>(store, "answers-by-author", KeyType.INT);
                    answersByQuestion = new Index<>(store, "answers-by-question", KeyType.INT);
                    commentsByTarget = new Index<>(store, "comments-by-target", KeyType.text(12));
                    votesByUserAndTarget =
                            new Index<>(store, "votes-by-user-and-target", KeyType.text(24));
                    questionsByKeyword = new InvertedIndex(store, "keywords");
                    questionText = new TextIndex(store, "text");
                    if (version < VERSION) {
                        indexEverything();
                        store.setVersion(VERSION);
                    }
                    return null;
                });
    }

    /** Runs work that only reads. Nothing changes until it ends. */
    public <T> T read(Store.Work<T> work) throws IOException {
        return store.read(work);
    }

    /** Runs work that changes records. If it throws, nothing changes. */
    public <T> T write(Store.Work<T> work) throws IOException {
        return store.write(work);
    }

    /** A look at the files and indexes. */
    public Engine engine() {
        return new Engine(
                store,
                questions,
                List.of(
                        new Engine.NamedIndex("users-by-email", usersByEmail),
                        new Engine.NamedIndex("questions-by-author", questionsByAuthor),
                        new Engine.NamedIndex("answers-by-author", answersByAuthor),
                        new Engine.NamedIndex("answers-by-question", answersByQuestion),
                        new Engine.NamedIndex("comments-by-target", commentsByTarget),
                        new Engine.NamedIndex("votes-by-user-and-target", votesByUserAndTarget)),
                questionsByAuthor,
                answersByQuestion,
                questionsByKeyword,
                questionText);
    }

    public User addUser(User draft) throws IOException {
        User user = users.create(draft::withId);
        usersByEmail.add(user.email(), user.id());
        return user;
    }

    public Optional<User> user(int id) throws IOException {
        return users.find(id);
    }

    public Optional<User> userByEmail(String email) throws IOException {
        OptionalInt id = usersByEmail.findFirst(email);
        return id.isEmpty() ? Optional.empty() : users.find(id.getAsInt());
    }

    /** Saves a user whose email has not changed. */
    public void updateUser(User user) throws IOException {
        users.update(user);
    }

    public Question addQuestion(Question draft) throws IOException {
        Question question = questions.create(draft::withId);
        index(question);
        questionText.update(question.id(), Map.of(), SearchTerms.weights(question, List.of()));
        return question;
    }

    public Optional<Question> question(int id) throws IOException {
        return questions.find(id);
    }

    /**
     * Up to {@code limit} active questions that pass the filter, newest first.
     *
     * @param before only questions with a lower id, which is how to ask for the next page
     */
    public List<Question> latestQuestions(int before, int limit, Predicate<Question> filter)
            throws IOException {
        List<Question> latest = new ArrayList<>();
        int newest = Math.min(questions.lastId(), before - 1);
        for (int id = newest; id > 0 && latest.size() < limit; id--) {
            questions.find(id).filter(Question::active).filter(filter).ifPresent(latest::add);
        }
        return latest;
    }

    public List<Question> questionsByAuthor(int authorId) throws IOException {
        return load(questions, questionsByAuthor.findAll(authorId));
    }

    /** Ids of the active questions that have the keyword. */
    public List<Integer> questionIdsByKeyword(String keyword) throws IOException {
        return questionsByKeyword.find(keyword).stream().map(InvertedIndex.Posting::id).toList();
    }

    /** Every keyword in use, and how many active questions have it. */
    public List<InvertedIndex.Term> keywords() throws IOException {
        return questionsByKeyword.terms();
    }

    /**
     * The active questions whose text, or that of an answer, contains any of the terms.
     *
     * @param terms as {@link SearchTerms#of} gives them
     */
    public List<TextIndex.Hit> searchText(List<String> terms) throws IOException {
        return questionText.search(terms);
    }

    /** Saves the question and updates the indexes. Searches do not find an archived question. */
    public void updateQuestion(Question question) throws IOException {
        Question previous = questions.get(question.id());
        questions.update(question);
        List<String> before = previous.active() ? previous.keywords() : List.of();
        List<String> after = question.active() ? question.keywords() : List.of();
        for (String keyword : before) {
            if (!after.contains(keyword)) {
                questionsByKeyword.remove(keyword, question.id());
            }
        }
        for (String keyword : after) {
            if (!before.contains(keyword)) {
                questionsByKeyword.add(keyword, question.id(), 1);
            }
        }
        if (!before.equals(after) || !previous.text().equals(question.text())) {
            List<Answer> written = answersByQuestion(question.id());
            questionText.update(
                    question.id(),
                    SearchTerms.weights(previous, written),
                    SearchTerms.weights(question, written));
        }
    }

    public Answer addAnswer(Answer draft) throws IOException {
        List<Answer> before = answersByQuestion(draft.questionId());
        Answer answer = answers.create(draft::withId);
        index(answer);
        answersChanged(answer.questionId(), before);
        return answer;
    }

    public Optional<Answer> answer(int id) throws IOException {
        return answers.find(id);
    }

    public List<Answer> answersByQuestion(int questionId) throws IOException {
        return load(answers, answersByQuestion.findAll(questionId));
    }

    public List<Answer> answersByAuthor(int authorId) throws IOException {
        return load(answers, answersByAuthor.findAll(authorId));
    }

    public void updateAnswer(Answer answer) throws IOException {
        Answer previous = answers.get(answer.id());
        if (previous.active() == answer.active() && previous.text().equals(answer.text())) {
            answers.update(answer);
            return;
        }
        List<Answer> before = answersByQuestion(answer.questionId());
        answers.update(answer);
        answersChanged(answer.questionId(), before);
    }

    public Comment addComment(Comment draft) throws IOException {
        Comment comment = comments.create(draft::withId);
        commentsByTarget.add(comment.target().key(), comment.id());
        return comment;
    }

    public List<Comment> commentsOn(Target target) throws IOException {
        return load(comments, commentsByTarget.findAll(target.key()));
    }

    public Vote addVote(Vote draft) throws IOException {
        Vote vote = votes.create(draft::withId);
        votesByUserAndTarget.add(voteKey(vote), vote.id());
        return vote;
    }

    public Optional<Vote> vote(int userId, Target target) throws IOException {
        OptionalInt id = votesByUserAndTarget.findFirst(voteKey(userId, target));
        return id.isEmpty() ? Optional.empty() : votes.find(id.getAsInt());
    }

    /** Saves a vote whose user and target have not changed. */
    public void updateVote(Vote vote) throws IOException {
        votes.update(vote);
    }

    /**
     * Reads every record and compares it with the indexes, and every total with the records it sums up.
     *
     * @throws IOException on the first thing that does not match
     */
    public void check() throws IOException {
        read(
                () -> {
                    checkRecords();
                    checkTotals();
                    return null;
                });
    }

    @Override
    public void close() throws IOException {
        try (lock) {
            store.close();
        }
    }

    private void checkRecords() throws IOException {
        List<User> allUsers = all(users);
        List<Question> allQuestions = all(questions);
        List<Answer> allAnswers = all(answers);
        List<Comment> allComments = all(comments);
        List<Vote> allVotes = all(votes);

        for (User user : allUsers) {
            check(usersByEmail.findAll(user.email()).contains(user.id()), "email of", user);
        }
        for (Question question : allQuestions) {
            int id = question.id();
            check(questionsByAuthor.findAll(question.authorId()).contains(id), "author of", id);
            for (String keyword : question.keywords()) {
                boolean found = questionIdsByKeyword(keyword).contains(id);
                check(found == question.active(), "keyword " + keyword + " of question", id);
            }
        }
        for (Answer answer : allAnswers) {
            int id = answer.id();
            check(answersByAuthor.findAll(answer.authorId()).contains(id), "author of", id);
            check(answersByQuestion.findAll(answer.questionId()).contains(id), "question of", id);
        }
        for (Comment comment : allComments) {
            List<Integer> found = commentsByTarget.findAll(comment.target().key());
            check(found.contains(comment.id()), "target of comment", comment.id());
        }
        for (Vote vote : allVotes) {
            check(votesByUserAndTarget.findAll(voteKey(vote)).contains(vote.id()), "vote", vote);
        }

        // With every record found, equal sizes mean that the indexes have nothing else.
        checkIndex(usersByEmail, allUsers.size());
        checkIndex(questionsByAuthor, allQuestions.size());
        checkIndex(answersByAuthor, allAnswers.size());
        checkIndex(answersByQuestion, allAnswers.size());
        checkIndex(commentsByTarget, allComments.size());
        checkIndex(votesByUserAndTarget, allVotes.size());
        questionsByKeyword.check();
        int keywords =
                allQuestions.stream().filter(Question::active).mapToInt(q -> q.keywords().size())
                        .sum();
        int indexed = keywords().stream().mapToInt(InvertedIndex.Term::records).sum();
        check(keywords == indexed, "size of", "keywords");

        Map<Integer, Map<String, Integer>> text = new HashMap<>();
        for (Question question : allQuestions) {
            Map<String, Integer> weights =
                    SearchTerms.weights(question, answersByQuestion(question.id()));
            if (!weights.isEmpty()) {
                text.put(question.id(), weights);
            }
        }
        questionText.check(text);
    }

    private void checkTotals() throws IOException {
        Totals totals = new Totals();
        for (User user : all(users)) {
            check(user.reputation() == totals.reputation(user.id()), "reputation of", user);
        }
        for (Question question : all(questions)) {
            check(question.equals(totals.applyTo(question)), "totals of question", question.id());
        }
        for (Answer answer : all(answers)) {
            check(answer.equals(totals.applyTo(answer)), "score of answer", answer.id());
        }
    }

    private static void checkIndex(Index<?> index, int expected) throws IOException {
        index.check();
        check(index.size() == expected, "size of", "an index");
    }

    private static void check(boolean condition, String what, Object subject) throws IOException {
        if (!condition) {
            throw new IOException("Damaged data: wrong " + what + " " + subject);
        }
    }

    /** Fills every index, and the totals that version 1 did not have or may have got wrong. */
    private void indexEverything() throws IOException {
        users.indexRecords();
        questions.indexRecords();
        answers.indexRecords();
        comments.indexRecords();
        votes.indexRecords();

        for (User user : all(users)) {
            usersByEmail.add(user.email(), user.id());
        }
        for (Comment comment : all(comments)) {
            commentsByTarget.add(comment.target().key(), comment.id());
        }
        for (Vote vote : all(votes)) {
            // Someone could vote twice if the first vote was interrupted before reaching its index.
            if (vote(vote.userId(), vote.target()).isPresent()) {
                votes.update(vote.changed(0, vote.createdAt()));
            }
            votesByUserAndTarget.add(voteKey(vote), vote.id());
        }
        for (Answer answer : all(answers)) {
            index(answer);
        }
        Totals totals = new Totals();
        for (Answer answer : all(answers)) {
            answers.update(totals.applyTo(answer));
        }
        for (Question question : all(questions)) {
            questions.update(totals.applyTo(question));
            index(question);
            questionText.update(
                    question.id(),
                    Map.of(),
                    SearchTerms.weights(question, answersByQuestion(question.id())));
        }
        for (User user : all(users)) {
            users.update(user.withReputation(totals.reputation(user.id())));
        }
    }

    private void index(Question question) throws IOException {
        questionsByAuthor.add(question.authorId(), question.id());
        if (question.active()) {
            for (String keyword : question.keywords()) {
                questionsByKeyword.add(keyword, question.id(), 1);
            }
        }
    }

    private void index(Answer answer) throws IOException {
        answersByAuthor.add(answer.authorId(), answer.id());
        answersByQuestion.add(answer.questionId(), answer.id());
    }

    /** Brings the count and the text index of a question up to date with its answers. */
    private void answersChanged(int questionId, List<Answer> before) throws IOException {
        Question question = questions.get(questionId);
        List<Answer> after = answersByQuestion(questionId);
        int count = (int) after.stream().filter(Answer::active).count();
        questions.update(question.withAnswerCount(count));
        questionText.update(
                questionId,
                SearchTerms.weights(question, before),
                SearchTerms.weights(question, after));
    }

    private static Closeable lock(Path folder) throws IOException {
        Files.createDirectories(folder);
        FileChannel channel =
                FileChannel.open(
                        folder.resolve("lock"),
                        StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE);
        boolean locked = false;
        try {
            locked = channel.tryLock() != null;
        } catch (OverlappingFileLockException e) {
            // This same program has it open.
        } finally {
            if (!locked) {
                channel.close();
            }
        }
        if (!locked) {
            throw new DatabaseInUseException(folder);
        }
        return channel;
    }

    private static String voteKey(Vote vote) {
        return voteKey(vote.userId(), vote.target());
    }

    private static String voteKey(int userId, Target target) {
        return userId + ":" + target.key();
    }

    private static <T> List<T> load(Repository<T> repository, List<Integer> ids)
            throws IOException {
        List<T> records = new ArrayList<>();
        for (int id : ids) {
            records.add(repository.get(id));
        }
        return records;
    }

    private static <T> List<T> all(Repository<T> repository) throws IOException {
        List<T> records = new ArrayList<>();
        for (int id = 1; id <= repository.lastId(); id++) {
            repository.find(id).ifPresent(records::add);
        }
        return records;
    }

    /** Scores and reputation, worked out again from the votes and the accepted answers. */
    private final class Totals {

        private final Map<Target, Integer> scores = new HashMap<>();
        private final Map<Integer, Integer> reputations = new HashMap<>();

        private Totals() throws IOException {
            for (Vote vote : all(votes)) {
                Target target = vote.target();
                scores.merge(target, vote.value(), Integer::sum);
                int author =
                        target.type() == Target.Type.QUESTION
                                ? questions.get(target.id()).authorId()
                                : answers.get(target.id()).authorId();
                reputations.merge(author, Reputation.ofVote(vote.value()), Integer::sum);
            }
            for (Question question : all(questions)) {
                if (question.acceptedAnswerId() != 0) {
                    Answer accepted = answers.get(question.acceptedAnswerId());
                    reputations.merge(
                            accepted.authorId(),
                            Reputation.ofAccepted(question, accepted),
                            Integer::sum);
                }
            }
        }

        private int reputation(int userId) {
            return reputations.getOrDefault(userId, 0);
        }

        private Question applyTo(Question question) throws IOException {
            long count =
                    answersByQuestion(question.id()).stream().filter(Answer::active).count();
            return question.withScore(scores.getOrDefault(question.target(), 0))
                    .withAnswerCount((int) count);
        }

        private Answer applyTo(Answer answer) {
            return answer.withScore(scores.getOrDefault(answer.target(), 0));
        }
    }
}
