package forum.web;

import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import forum.domain.User;
import forum.service.AccountService;
import forum.service.ForumService;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gathers what the pages show: posts with their authors and what the reader can do. */
@Component
class Pages {

    /**
     * @param initial the first letter of the name, for the picture
     * @param color which of the colors for pictures to use
     */
    record Author(int id, String name, int reputation, String initial, int color) {}

    /**
     * @param text how long ago, or the date when it was long ago
     */
    record When(String text, String full, String machine) {}

    record Item(
            int id,
            List<Markdown.Segment> title,
            List<Markdown.Segment> snippet,
            List<String> keywords,
            int score,
            int answers,
            boolean solved,
            Author author,
            When when,
            boolean active) {}

    /**
     * A question or an answer. Only its author can change it.
     *
     * @param source the text as it was written
     * @param html the text as it is shown, already safe
     * @param vote what the reader voted: 1, -1 or 0
     */
    record Post(
            int id,
            String source,
            String html,
            int score,
            Author author,
            When when,
            boolean own,
            int vote,
            boolean accepted,
            List<Note> comments) {}

    record Note(String text, Author author, When when) {}

    record QuestionPage(Post question, String title, List<String> keywords, List<Post> answers) {}

    record AnswerItem(int questionId, int id, String question, int score, boolean accepted) {}

    private static final int COLORS = 6;
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZONE);
    private static final DateTimeFormatter FULL =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZONE);

    private final ForumService forum;
    private final AccountService accounts;

    Pages(ForumService forum, AccountService accounts) {
        this.forum = forum;
        this.accounts = accounts;
    }

    /**
     * @param terms the words to highlight, as a search gives them
     */
    List<Item> list(List<Question> questions, Collection<String> terms) throws IOException {
        List<Item> items = new ArrayList<>();
        for (Question question : questions) {
            items.add(
                    new Item(
                            question.id(),
                            Markdown.highlight(question.title(), terms),
                            Markdown.snippet(question.details(), terms),
                            question.keywords(),
                            question.score(),
                            question.answerCount(),
                            question.acceptedAnswerId() != 0,
                            author(question.authorId()),
                            when(question.createdAt()),
                            question.active()));
        }
        return items;
    }

    /**
     * @param member who is reading, or null
     */
    QuestionPage question(int id, Member member) throws IOException {
        Question question = forum.question(id);
        List<Post> answers = new ArrayList<>();
        for (Answer answer : forum.answersTo(id)) {
            answers.add(
                    post(
                            answer.target(),
                            answer.text(),
                            answer.score(),
                            answer.authorId(),
                            answer.createdAt(),
                            answer.id() == question.acceptedAnswerId(),
                            member));
        }
        Post post =
                post(
                        question.target(),
                        question.details(),
                        question.score(),
                        question.authorId(),
                        question.createdAt(),
                        false,
                        member);
        return new QuestionPage(post, question.title(), question.keywords(), answers);
    }

    /** The answers of someone, with the questions they answer. */
    List<AnswerItem> answersBy(int userId) throws IOException {
        List<AnswerItem> items = new ArrayList<>();
        for (Answer answer : forum.answersBy(userId)) {
            Question question = forum.question(answer.questionId());
            items.add(
                    new AnswerItem(
                            question.id(),
                            answer.id(),
                            question.title(),
                            answer.score(),
                            question.acceptedAnswerId() == answer.id()));
        }
        return items;
    }

    Author author(int userId) throws IOException {
        User user = accounts.user(userId);
        String initial = user.name().substring(0, user.name().offsetByCodePoints(0, 1));
        return new Author(
                user.id(),
                user.name(),
                user.reputation(),
                initial.toUpperCase(),
                user.id() % COLORS);
    }

    private Post post(
            Target target,
            String text,
            int score,
            int authorId,
            Instant createdAt,
            boolean accepted,
            Member member)
            throws IOException {
        List<Note> comments = new ArrayList<>();
        for (Comment comment : forum.commentsOn(target)) {
            comments.add(
                    new Note(
                            comment.text(),
                            author(comment.authorId()),
                            when(comment.createdAt())));
        }
        return new Post(
                target.id(),
                text,
                Markdown.toHtml(text),
                score,
                author(authorId),
                when(createdAt),
                member != null && member.id() == authorId,
                member == null ? 0 : forum.voteOf(member.id(), target),
                accepted,
                comments);
    }

    private static When when(Instant instant) {
        long minutes = Duration.between(instant, Instant.now()).toMinutes();
        String text;
        if (minutes < 1) {
            text = "agora";
        } else if (minutes < 60) {
            text = "há " + minutes + " min";
        } else if (minutes < 24 * 60) {
            text = "há " + minutes / 60 + " h";
        } else if (minutes < 30 * 24 * 60) {
            long days = minutes / (24 * 60);
            text = days == 1 ? "há 1 dia" : "há " + days + " dias";
        } else {
            text = "em " + DATE.format(instant);
        }
        return new When(text, FULL.format(instant), instant.toString());
    }
}
