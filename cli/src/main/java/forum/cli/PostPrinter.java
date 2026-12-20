package forum.cli;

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
import java.util.List;

/** Writes questions, answers and comments to the terminal. */
final class PostPrinter {

    private static final String LINE = "-".repeat(50);

    private final Terminal terminal;
    private final AccountService accounts;
    private final ForumService forum;
    private final DateTimeFormatter dates;

    PostPrinter(Terminal terminal, AccountService accounts, ForumService forum, ZoneId timeZone) {
        this.terminal = terminal;
        this.accounts = accounts;
        this.forum = forum;
        this.dates = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(timeZone);
    }

    /** One numbered line per question, plus its keywords. */
    void list(List<Question> questions) {
        for (int i = 0; i < questions.size(); i++) {
            Question question = questions.get(i);
            terminal.print(
                    "  " + (i + 1) + ") " + question.title() + " [nota " + question.score() + "]"
                            + (question.active() ? "" : " [arquivada]"));
            terminal.print("     " + String.join(", ", question.keywords()));
        }
    }

    /** The question with its comments, and the given answers with theirs. */
    void page(Question question, List<Answer> answers) throws IOException {
        terminal.print("\n" + LINE);
        terminal.print(question.text());
        terminal.print(details(question.authorId(), question.createdAt(), question.score()));
        terminal.print("Palavras-chave: " + String.join(", ", question.keywords()));
        comments(question.target());
        terminal.print(LINE);
        terminal.print(answers.isEmpty() ? "Ainda não há respostas." : "RESPOSTAS");
        for (int i = 0; i < answers.size(); i++) {
            Answer answer = answers.get(i);
            String mark = answer.id() == question.acceptedAnswerId() ? "[aceita] " : "";
            terminal.print("\n" + (i + 1) + ") " + mark + answer.text());
            terminal.print(details(answer.authorId(), answer.createdAt(), answer.score()));
            comments(answer.target());
        }
    }

    private void comments(Target target) throws IOException {
        for (Comment comment : forum.commentsOn(target)) {
            terminal.print(
                    "    > " + comment.text() + " (" + accounts.nameOf(comment.authorId()) + ", "
                            + dates.format(comment.createdAt()) + ")");
        }
    }

    private String details(int authorId, Instant createdAt, int score) throws IOException {
        return "Por " + accounts.nameOf(authorId) + " em " + dates.format(createdAt)
                + " | nota " + score;
    }
}
