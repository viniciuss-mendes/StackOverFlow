package forum.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import forum.data.DatabaseInUseException;
import forum.data.ForumDatabase;
import forum.domain.User;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AccountServiceTest {

    private static final char[] PASSWORD = "senha-secreta".toCharArray();

    @TempDir Path folder;
    private ForumDatabase database;
    private AccountService accounts;

    @BeforeEach
    void open() throws IOException {
        database = new ForumDatabase(folder);
        accounts = new AccountService(database, new PasswordHasher(10));
    }

    @AfterEach
    void close() throws IOException {
        database.close();
    }

    @Test
    void signsInWithAnyCaseInTheEmail() throws IOException {
        User user = accounts.register("Ana", " Ana@Example.com ", PASSWORD);

        assertEquals("ana@example.com", user.email());
        assertEquals(user.id(), accounts.signIn("ANA@example.com", PASSWORD).orElseThrow().id());
        assertTrue(accounts.signIn("ana@example.com", "outra-senha".toCharArray()).isEmpty());
        assertTrue(accounts.signIn("bia@example.com", PASSWORD).isEmpty());
        assertTrue(accounts.signIn("a".repeat(200) + "@example.com", PASSWORD).isEmpty());
    }

    @Test
    void neverStoresThePassword() throws IOException {
        User ana = accounts.register("Ana", "ana@example.com", PASSWORD);
        User bia = accounts.register("Bia", "bia@example.com", PASSWORD);
        database.close();

        assertNotEquals(ana.passwordHash(), bia.passwordHash());
        assertFalse(ana.toString().contains(ana.passwordHash()));
        String file =
                new String(Files.readAllBytes(folder.resolve("users.db")), StandardCharsets.UTF_8);
        assertTrue(file.contains("ana@example.com"));
        assertFalse(file.contains("senha-secreta"));
    }

    @Test
    void refusesInvalidSignUps() throws IOException {
        accounts.register("Ana", "ana@example.com", PASSWORD);

        for (String email :
                List.of("ana@example.com", "", "ana", "ana@x", "a b@x.com", "a".repeat(120) + "@x.com")) {
            assertThrows(
                    ForumException.class, () -> accounts.register("X", email, PASSWORD), email);
        }
        assertThrows(ForumException.class, () -> accounts.register(" ", "b@x.com", PASSWORD));
        assertThrows(
                ForumException.class,
                () -> accounts.register("B", "b@x.com", "curta".toCharArray()));
        accounts.register("B", "b@empresa.technology", PASSWORD);
    }

    @Test
    void changingThePasswordNeedsTheCurrentOne() throws IOException {
        User user = accounts.register("Ana", "ana@example.com", PASSWORD);
        char[] replacement = "nova-senha-1".toCharArray();

        assertThrows(
                ForumException.class,
                () -> accounts.changePassword(user.id(), replacement, replacement));
        accounts.changePassword(user.id(), PASSWORD, replacement);

        assertTrue(accounts.signIn(user.email(), PASSWORD).isEmpty());
        assertTrue(accounts.signIn(user.email(), replacement).isPresent());
    }

    @Test
    void longPasswordsAreRefusedInsteadOfHashed() throws IOException {
        char[] huge = "x".repeat(201).toCharArray();
        assertThrows(ForumException.class, () -> accounts.register("Ana", "ana@example.com", huge));
        assertTrue(accounts.signIn("ana@example.com", huge).isEmpty());
    }

    @Test
    void refusesToOpenTheSameDataTwice() {
        assertThrows(DatabaseInUseException.class, () -> new ForumDatabase(folder));
    }
}
