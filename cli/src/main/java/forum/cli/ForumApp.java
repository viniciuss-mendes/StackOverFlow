package forum.cli;

import forum.domain.User;
import forum.service.AccountService;
import forum.service.ForumException;
import forum.service.ForumService;
import java.io.IOException;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/** The screens before and right after signing in. */
public final class ForumApp {

    private static final int MAX_ATTEMPTS = 3;

    private final Terminal terminal;
    private final AccountService accounts;
    private final ForumService forum;
    private final PostPrinter printer;

    public ForumApp(
            Terminal terminal, AccountService accounts, ForumService forum, ZoneId timeZone) {
        this.terminal = terminal;
        this.accounts = accounts;
        this.forum = forum;
        this.printer = new PostPrinter(terminal, accounts, forum, timeZone);
    }

    /** Runs until the user leaves or the input ends. */
    public void run() throws IOException {
        terminal.print("=== Fórum de perguntas e respostas ===");
        try {
            while (true) {
                int option =
                        terminal.choose("ACESSO", List.of("Entrar", "Criar conta"), "Encerrar");
                switch (option) {
                    case 1 -> attempt(this::signIn);
                    case 2 -> attempt(this::signUp);
                    default -> {
                        terminal.print("Até logo!");
                        return;
                    }
                }
            }
        } catch (EndOfInputException e) {
            terminal.print("");
        }
    }

    private void signUp() throws IOException {
        terminal.print("\nCRIAR CONTA");
        String email = accounts.requireAvailable(terminal.ask("E-mail"));
        String name = terminal.ask("Nome");
        char[] password =
                terminal.askPassword(
                        "Senha (mínimo de " + AccountService.MIN_PASSWORD_LENGTH + " caracteres)");
        if (!terminal.confirm("Criar a conta de " + email + "?")) {
            terminal.print("Cadastro cancelado.");
            return;
        }
        accounts.register(name, email, password);
        terminal.print("Conta criada. Agora é só entrar.");
    }

    private void signIn() throws IOException {
        terminal.print("\nENTRAR");
        String email = terminal.ask("E-mail");
        for (int left = MAX_ATTEMPTS - 1; left >= 0; left--) {
            Optional<User> user = accounts.signIn(email, terminal.askPassword("Senha"));
            if (user.isPresent()) {
                home(user.get());
                return;
            }
            terminal.print("E-mail ou senha incorretos. Tentativas restantes: " + left);
        }
    }

    private void home(User user) throws IOException {
        terminal.print("\nOlá, " + user.name() + "!");
        QuestionScreens questions = new QuestionScreens(terminal, forum, printer, user.id());
        while (true) {
            int option =
                    terminal.choose(
                            "INÍCIO",
                            List.of(
                                    "Fazer uma pergunta",
                                    "Buscar perguntas",
                                    "Minhas perguntas",
                                    "Trocar senha"),
                            "Sair da conta");
            switch (option) {
                case 1 -> attempt(questions::ask);
                case 2 -> attempt(questions::search);
                case 3 -> attempt(questions::manageOwn);
                case 4 -> attempt(() -> changePassword(user));
                default -> {
                    return;
                }
            }
        }
    }

    private void changePassword(User user) throws IOException {
        char[] current = terminal.askPassword("Senha atual");
        char[] replacement = terminal.askPassword("Nova senha");
        accounts.changePassword(user.id(), current, replacement);
        terminal.print("Senha alterada.");
    }

    /** Shows why a request was refused and goes back to the menu. */
    private void attempt(Action action) throws IOException {
        try {
            action.run();
        } catch (ForumException e) {
            terminal.print(e.getMessage());
        }
    }

    @FunctionalInterface
    private interface Action {
        void run() throws IOException;
    }
}
