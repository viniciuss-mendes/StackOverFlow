package forum.data;

import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import forum.domain.User;
import forum.domain.Vote;
import forum.storage.RecordCodec;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The binary format of each record. Fields are read in the order they are written. New fields go to the
 * end, so that records from older versions, which stop before them, can still be read.
 */
final class Codecs {

    /** Version 1 only had 1, for a positive vote, and 0, for a negative one. */
    private static final int VOTE_TAKEN_BACK = 2;

    static final RecordCodec<User> USER =
            new RecordCodec<>() {
                @Override
                public void write(User user, DataOutput out) throws IOException {
                    out.writeInt(user.id());
                    out.writeUTF(user.name());
                    out.writeUTF(user.email());
                    out.writeUTF(user.passwordHash());
                    out.writeInt(user.reputation());
                }

                @Override
                public User read(DataInputStream in) throws IOException {
                    return new User(
                            in.readInt(),
                            in.readUTF(),
                            in.readUTF(),
                            in.readUTF(),
                            readNewerInt(in));
                }
            };

    static final RecordCodec<Question> QUESTION =
            new RecordCodec<>() {
                @Override
                public void write(Question question, DataOutput out) throws IOException {
                    out.writeInt(question.id());
                    out.writeInt(question.authorId());
                    out.writeLong(question.createdAt().toEpochMilli());
                    out.writeInt(question.score());
                    out.writeUTF(question.text());
                    out.writeInt(question.keywords().size());
                    for (String keyword : question.keywords()) {
                        out.writeUTF(keyword);
                    }
                    out.writeBoolean(question.active());
                    out.writeInt(question.acceptedAnswerId());
                    out.writeInt(question.answerCount());
                }

                @Override
                public Question read(DataInputStream in) throws IOException {
                    int id = in.readInt();
                    int authorId = in.readInt();
                    Instant createdAt = Instant.ofEpochMilli(in.readLong());
                    int score = in.readInt();
                    String text = in.readUTF();
                    int count = in.readInt();
                    List<String> keywords = new ArrayList<>();
                    for (int i = 0; i < count; i++) {
                        keywords.add(in.readUTF());
                    }
                    return new Question(
                            id,
                            authorId,
                            createdAt,
                            score,
                            text,
                            keywords,
                            in.readBoolean(),
                            readNewerInt(in),
                            readNewerInt(in));
                }
            };

    static final RecordCodec<Answer> ANSWER =
            new RecordCodec<>() {
                @Override
                public void write(Answer answer, DataOutput out) throws IOException {
                    out.writeInt(answer.id());
                    out.writeInt(answer.authorId());
                    out.writeInt(answer.questionId());
                    out.writeLong(answer.createdAt().toEpochMilli());
                    out.writeInt(answer.score());
                    out.writeUTF(answer.text());
                    out.writeBoolean(answer.active());
                }

                @Override
                public Answer read(DataInputStream in) throws IOException {
                    return new Answer(
                            in.readInt(),
                            in.readInt(),
                            in.readInt(),
                            Instant.ofEpochMilli(in.readLong()),
                            in.readInt(),
                            in.readUTF(),
                            in.readBoolean());
                }
            };

    static final RecordCodec<Comment> COMMENT =
            new RecordCodec<>() {
                @Override
                public void write(Comment comment, DataOutput out) throws IOException {
                    out.writeInt(comment.id());
                    out.writeInt(comment.authorId());
                    writeTarget(comment.target(), out);
                    out.writeLong(comment.createdAt().toEpochMilli());
                    out.writeUTF(comment.text());
                }

                @Override
                public Comment read(DataInputStream in) throws IOException {
                    return new Comment(
                            in.readInt(),
                            in.readInt(),
                            readTarget(in),
                            Instant.ofEpochMilli(in.readLong()),
                            in.readUTF());
                }
            };

    static final RecordCodec<Vote> VOTE =
            new RecordCodec<>() {
                @Override
                public void write(Vote vote, DataOutput out) throws IOException {
                    out.writeInt(vote.id());
                    out.writeInt(vote.userId());
                    writeTarget(vote.target(), out);
                    out.writeByte(vote.value() == 0 ? VOTE_TAKEN_BACK : vote.value() > 0 ? 1 : 0);
                    out.writeLong(vote.createdAt().toEpochMilli());
                }

                @Override
                public Vote read(DataInputStream in) throws IOException {
                    int id = in.readInt();
                    int userId = in.readInt();
                    Target target = readTarget(in);
                    byte kind = in.readByte();
                    int value = kind == VOTE_TAKEN_BACK ? 0 : kind == 1 ? 1 : -1;
                    return new Vote(
                            id, userId, target, value, Instant.ofEpochMilli(in.readLong()));
                }
            };

    private Codecs() {}

    /** Reads a field that version 1 did not have. Its records get zero. */
    private static int readNewerInt(DataInputStream in) throws IOException {
        return in.available() > 0 ? in.readInt() : 0;
    }

    private static void writeTarget(Target target, DataOutput out) throws IOException {
        out.writeBoolean(target.type() == Target.Type.QUESTION);
        out.writeInt(target.id());
    }

    private static Target readTarget(DataInputStream in) throws IOException {
        Target.Type type = in.readBoolean() ? Target.Type.QUESTION : Target.Type.ANSWER;
        return new Target(type, in.readInt());
    }
}
