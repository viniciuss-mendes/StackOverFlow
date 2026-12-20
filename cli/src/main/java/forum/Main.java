package forum;

import forum.cli.ForumApp;
import forum.cli.Terminal;
import forum.data.DatabaseInUseException;
import forum.data.ForumDatabase;
import forum.service.AccountService;
import forum.service.ForumService;
import forum.service.PasswordHasher;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;

public final class Main {

    private Main() {}

    /**
     * @param args optionally, the folder where the data is kept. Defaults to {@code data}.
     */
    public static void main(String[] args) {
        Path folder = Path.of(args.length > 0 ? args[0] : "data");
        Terminal terminal = Terminal.system();
        try (ForumDatabase database = new ForumDatabase(folder)) {
            new ForumApp(
                            terminal,
                            new AccountService(database, new PasswordHasher()),
                            new ForumService(database, Clock.systemUTC()),
                            ZoneId.systemDefault())
                    .run();
        } catch (DatabaseInUseException e) {
            terminal.print("O programa já está aberto em outra janela.");
            System.exit(1);
        } catch (IOException e) {
            terminal.print("Não foi possível acessar os dados: " + e.getMessage());
            System.exit(1);
        }
    }
}
