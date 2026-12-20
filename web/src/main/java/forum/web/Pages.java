package forum.web;

import forum.domain.Answer;
import forum.domain.Comment;
import forum.domain.Question;
import forum.domain.Target;
import forum.service.AccountService;
import forum.service.ForumService;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gathers what the pages show: posts with the names of their authors and what can be done. */
@Component
class Pages {

    record Item(
            int id,
            String title,
            List<String> keywords,
            int score,
            int answers,
            String author,
            String date,
            boolean active) {}

    /** A question or an answer. Only its author can change it, and people vote once. */
    record Post(
            int id,
            String text,
            int score,
            String author,
            String date,
            boolean own,
            boolean canVote,
            List<Note> comments) {}

    record Note(String text, String author, String date) {}

    /**
     * @param title the first line of the question
     * @param details the other lines, which may be empty
     */
    record QuestionPage(
            Post question,
            String title,
            String details,
            List<String> keywords,
            List<Post> answers) {}

    private static final DateTimeFormatter DATES =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final ForumService forum;
    private final AccountService accounts;

    Pages(ForumService forum, AccountService accounts) {
        this.forum = forum;
        this.accounts = accounts;
    }

    List<Item> list(List<Question> questions) throws IOException {
        List<Item> items = new ArrayList<>();
        for (Question question : questions) {
            items.add(
                    new Item(
                            question.id(),
                            question.summary(),
                            question.keywords(),
                            question.score(),
                            forum.answersTo(question.id()).size(),
                            accounts.nameOf(question.authorId()),
                            date(question.createdAt()),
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
                            member));
        }
        Post post =
                post(
                        question.target(),
                        question.text(),
                        question.score(),
                        question.authorId(),
                        question.createdAt(),
                        member);
        String title = question.summary();
        String details = question.text().substring(title.length()).strip();
        return new QuestionPage(post, title, details, question.keywords(), answers);
    }

    private Post post(
            Target target, String text, int score, int authorId, Instant createdAt, Member member)
            throws IOException {
        List<Note> comments = new ArrayList<>();
        for (Comment comment : forum.commentsOn(target)) {
            comments.add(
                    new Note(
                            comment.text(),
                            accounts.nameOf(comment.authorId()),
                            date(comment.createdAt())));
        }
        return new Post(
                target.id(),
                text,
                score,
                accounts.nameOf(authorId),
                date(createdAt),
                member != null && member.id() == authorId,
                member != null && !forum.hasVoted(member.id(), target),
                comments);
    }

    private static String date(Instant instant) {
        return DATES.format(instant);
    }
}
