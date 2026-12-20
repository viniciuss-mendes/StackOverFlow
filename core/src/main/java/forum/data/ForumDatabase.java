package forum.data;

import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import forum.domain.User;
import forum.domain.Vote;
import forum.storage.Index;
import forum.storage.InvertedIndex;
import forum.storage.KeyType;
import forum.storage.Repository;
import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Every record of the forum, with the indexes that find them. Keeps both in step.
 *
 * <p>Not safe for use by several threads: the services take care of that.
 */
public final class ForumDatabase implements Closeable {

    /** Longest email, in UTF-8 bytes. */
    public static final int MAX_EMAIL_BYTES = 120;

    private static final int IDS_PER_BLOCK = 16;

    private final Deque<Closeable> open = new ArrayDeque<>();
    private final Repository<User> users;
    private final Repository<Question> questions;
    private final Repository<Answer> answers;
    private final Repository<Comment> comments;
    private final Repository<Vote> votes;
    private final Index<String> usersByEmail;
    private final Index<Integer> questionsByAuthor;
    private final Index<Integer> answersByQuestion;
    private final Index<String> commentsByTarget;
    private final Index<String> votesByUserAndTarget;
    private final InvertedIndex questionsByKeyword;

    public ForumDatabase(Path folder) throws IOException {
        Files.createDirectories(folder);
        try {
            lock(folder);
            users = keep(new Repository<>(folder, "users", Codecs.USER, User::id));
            questions = keep(new Repository<>(folder, "questions", Codecs.QUESTION, Question::id));
            answers = keep(new Repository<>(folder, "answers", Codecs.ANSWER, Answer::id));
            comments = keep(new Repository<>(folder, "comments", Codecs.COMMENT, Comment::id));
            votes = keep(new Repository<>(folder, "votes", Codecs.VOTE, Vote::id));
            usersByEmail = textIndex(folder, "users-by-email", MAX_EMAIL_BYTES);
            questionsByAuthor = idIndex(folder, "questions-by-author");
            answersByQuestion = idIndex(folder, "answers-by-question");
            commentsByTarget = textIndex(folder, "comments-by-target", 12);
            votesByUserAndTarget = textIndex(folder, "votes-by-user-and-target", 24);
            questionsByKeyword =
                    keep(
                            new InvertedIndex(
                                    folder.resolve("keywords.idx"),
                                    folder.resolve("keyword-blocks.idx"),
                                    IDS_PER_BLOCK));
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        }
    }

    public User addUser(User draft) throws IOException {
        User user =
                users.create(
                        id -> new User(id, draft.name(), draft.email(), draft.passwordHash()));
        usersByEmail.add(user.email(), user.id());
        return user;
    }

    public User user(int id) throws IOException {
        return users.get(id);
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
        Question question =
                questions.create(
                        id ->
                                new Question(
                                        id,
                                        draft.authorId(),
                                        draft.createdAt(),
                                        draft.score(),
                                        draft.text(),
                                        draft.keywords(),
                                        draft.active()));
        questionsByAuthor.add(question.authorId(), question.id());
        for (String keyword : question.keywords()) {
            questionsByKeyword.add(keyword, question.id());
        }
        return question;
    }

    public Optional<Question> question(int id) throws IOException {
        return questions.find(id);
    }

    /** Up to {@code limit} active questions, newest first. */
    public List<Question> latestQuestions(int limit) throws IOException {
        List<Question> latest = new ArrayList<>();
        for (int id = questions.lastId(); id > 0 && latest.size() < limit; id--) {
            questions.find(id).filter(Question::active).ifPresent(latest::add);
        }
        return latest;
    }

    public List<Question> questionsByAuthor(int authorId) throws IOException {
        return load(questions, questionsByAuthor.findAll(authorId));
    }

    /** Ids of the active questions that have the keyword. */
    public List<Integer> questionIdsByKeyword(String keyword) throws IOException {
        return questionsByKeyword.find(keyword);
    }

    /** Saves the question and updates its keywords. An archived question has none in the index. */
    public void updateQuestion(Question question) throws IOException {
        Question previous = questions.get(question.id());
        List<String> before = previous.active() ? previous.keywords() : List.of();
        List<String> after = question.active() ? question.keywords() : List.of();
        questions.update(question);
        for (String keyword : before) {
            if (!after.contains(keyword)) {
                questionsByKeyword.remove(keyword, question.id());
            }
        }
        for (String keyword : after) {
            if (!before.contains(keyword)) {
                questionsByKeyword.add(keyword, question.id());
            }
        }
    }

    public Answer addAnswer(Answer draft) throws IOException {
        Answer answer =
                answers.create(
                        id ->
                                new Answer(
                                        id,
                                        draft.authorId(),
                                        draft.questionId(),
                                        draft.createdAt(),
                                        draft.score(),
                                        draft.text(),
                                        draft.active()));
        answersByQuestion.add(answer.questionId(), answer.id());
        return answer;
    }

    public Optional<Answer> answer(int id) throws IOException {
        return answers.find(id);
    }

    public List<Answer> answersByQuestion(int questionId) throws IOException {
        return load(answers, answersByQuestion.findAll(questionId));
    }

    public void updateAnswer(Answer answer) throws IOException {
        answers.update(answer);
    }

    public Comment addComment(Comment draft) throws IOException {
        Comment comment =
                comments.create(
                        id ->
                                new Comment(
                                        id,
                                        draft.authorId(),
                                        draft.target(),
                                        draft.createdAt(),
                                        draft.text()));
        commentsByTarget.add(comment.target().key(), comment.id());
        return comment;
    }

    public List<Comment> commentsOn(Target target) throws IOException {
        return load(comments, commentsByTarget.findAll(target.key()));
    }

    public void addVote(Vote draft) throws IOException {
        Vote vote =
                votes.create(
                        id ->
                                new Vote(
                                        id,
                                        draft.userId(),
                                        draft.target(),
                                        draft.positive(),
                                        draft.createdAt()));
        votesByUserAndTarget.add(voteKey(vote.userId(), vote.target()), vote.id());
    }

    public boolean hasVoted(int userId, Target target) throws IOException {
        return votesByUserAndTarget.findFirst(voteKey(userId, target)).isPresent();
    }

    /** Closes every file, even when closing one of them fails. */
    @Override
    public void close() throws IOException {
        IOException failure = null;
        while (!open.isEmpty()) {
            try {
                open.pop().close();
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /** Two programs writing to the same files would corrupt them. */
    private void lock(Path folder) throws IOException {
        FileChannel channel =
                keep(
                        FileChannel.open(
                                folder.resolve("lock"),
                                StandardOpenOption.CREATE,
                                StandardOpenOption.WRITE));
        boolean locked;
        try {
            locked = channel.tryLock() != null;
        } catch (OverlappingFileLockException e) {
            locked = false;
        }
        if (!locked) {
            throw new DatabaseInUseException(folder);
        }
    }

    private Index<Integer> idIndex(Path folder, String name) throws IOException {
        return keep(new Index<>(folder.resolve(name + ".idx"), KeyType.INT));
    }

    private Index<String> textIndex(Path folder, String name, int maxBytes) throws IOException {
        return keep(new Index<>(folder.resolve(name + ".idx"), KeyType.text(maxBytes)));
    }

    private <C extends Closeable> C keep(C resource) {
        open.push(resource);
        return resource;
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
}
