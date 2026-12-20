package forum.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import forum.data.ForumDatabase;
import forum.service.AccountService;
import forum.service.ForumService;
import forum.service.PasswordHasher;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Whole sessions, typed line by line. */
class ForumAppTest {

    private static final String[] SIGN_UP = {"2", "ana@example.com", "Ana", "senha-secreta", "s"};
    private static final String[] SIGN_IN = {"1", "ana@example.com", "senha-secreta"};

    @TempDir Path folder;

    private String run(String lineEnding, String[]... parts) throws IOException {
        StringBuilder input = new StringBuilder();
        for (String[] part : parts) {
            for (String line : part) {
                input.append(line).append(lineEnding);
            }
        }
        StringWriter output = new StringWriter();
        Clock clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC);
        try (ForumDatabase database = new ForumDatabase(folder)) {
            new ForumApp(
                            new Terminal(
                                    new StringReader(input.toString()), new PrintWriter(output)),
                            new AccountService(database, new PasswordHasher()),
                            new ForumService(database, clock),
                            ZoneOffset.UTC)
                    .run();
        }
        return output.toString();
    }

    private static String[] lines(String... lines) {
        return lines;
    }

    @Test
    void asksFindsAnswersCommentsAndVotes() throws IOException {
        String output =
                run(
                        "\n",
                        SIGN_UP,
                        SIGN_IN,
                        lines("1", "Como ordenar uma lista?", "Java;Coleções", "s"),
                        lines("2", "[java] listas", "1"),
                        lines("1", "Use List.sort.", "s"),
                        lines("2", "1", "Funcionou!", "s"),
                        lines("5", "1"),
                        lines("3", "0", "2"),
                        lines("0", "0"),
                        lines("2", "bruno@example.com", "Bruno", "senha-secreta", "s"),
                        lines("1", "bruno@example.com", "senha-secreta"),
                        lines("2", "coleções", "1", "3", "0", "2", "3", "0", "0"),
                        lines("0", "0", "0"));

        assertTrue(output.contains("Conta criada."));
        assertTrue(output.contains("1) [aceita] Use List.sort."));
        assertTrue(output.contains("> Funcionou! (Ana, 02/01/2026 03:04)"));
        assertTrue(output.contains("Por Ana em 02/01/2026 03:04 | nota -1"));
        assertTrue(output.contains("Seu voto atual: não gostei."));
        assertTrue(output.contains("Não dá para votar no que você escreveu."));
        assertTrue(output.stripTrailing().endsWith("Até logo!"));
    }

    @Test
    void acceptsWindowsLineEndings() throws IOException {
        String output = run("\r\n", SIGN_UP, SIGN_IN, lines("0", "0"));

        assertTrue(output.contains("Olá, Ana!"));
    }

    @Test
    void asksAgainAfterInvalidInput() throws IOException {
        String output = run("\n", lines("abc", "", "9", "-1", "99999999999", "0"));

        assertEquals(5, output.split("Digite um número de 0 a 2.", -1).length - 1);
        assertTrue(output.contains("Até logo!"));
    }

    @Test
    void editsAndArchivesOwnPosts() throws IOException {
        String output =
                run(
                        "\n",
                        SIGN_UP,
                        SIGN_IN,
                        lines("1", "Primeira", "java", "s"),
                        lines("1", "Segunda", "java", "s"),
                        lines("3", "1", "3", "s"),
                        lines("3", "2", "2", "Segunda revisada", "", "s"),
                        lines("3", "2", "1"),
                        lines("1", "Resposta", "s", "4", "1", "2", "s", "4", "0"),
                        lines("3", "1"),
                        lines("0", "0"));

        assertTrue(output.contains("1) Primeira [nota 0] [arquivada]"));
        assertTrue(output.contains("2) Segunda revisada [nota 0]"));
        assertTrue(output.contains("Resposta arquivada."));
        assertTrue(output.contains("Você não tem respostas nesta pergunta."));
        assertTrue(output.contains("Perguntas arquivadas não podem ser alteradas."));
    }

    @Test
    void stopsAfterThreeWrongPasswords() throws IOException {
        String output =
                run("\n", SIGN_UP, lines("1", "ana@example.com", "errada", "errada", "errada", "0"));

        assertTrue(output.contains("Tentativas restantes: 0"));
        assertFalse(output.contains("Olá"));
    }

    @Test
    void endsWhenTheInputEnds() throws IOException {
        assertFalse(run("\n", lines("2", "ana@example.com")).contains("Conta criada."));
    }
}
