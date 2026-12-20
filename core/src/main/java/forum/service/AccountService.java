package forum.service;

import forum.data.ForumDatabase;
import forum.domain.User;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Sign-up, sign-in and passwords. Safe for several threads. Hashing is slow on purpose, so it runs
 * outside the transactions, which would make everyone else wait.
 */
public final class AccountService {

    public static final int MIN_PASSWORD_LENGTH = 8;

    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_PASSWORD_LENGTH = 200;
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+");

    private final ForumDatabase database;
    private final PasswordHasher hasher;
    /** Compared with the password when there is no account, to take the same time. */
    private final String hashOfNobody;

    public AccountService(ForumDatabase database, PasswordHasher hasher) {
        this.database = database;
        this.hasher = hasher;
        this.hashOfNobody = hasher.hash(UUID.randomUUID().toString().toCharArray());
    }

    public User register(String name, String email, char[] password) throws IOException {
        String cleanEmail = requireAvailable(email);
        String cleanName = Texts.line(name);
        if (cleanName.isEmpty()) {
            throw new ForumException("Informe o nome.");
        }
        if (cleanName.length() > MAX_NAME_LENGTH) {
            throw new ForumException("O nome passa de " + MAX_NAME_LENGTH + " caracteres.");
        }
        requireStrong(password);
        String hash = hasher.hash(password);
        return database.write(
                () -> {
                    // Someone may have taken the email in the meantime.
                    requireAvailable(cleanEmail);
                    return database.addUser(User.draft(cleanName, cleanEmail, hash));
                });
    }

    /** Checks an email before asking for the rest of the sign-up, and returns it normalized. */
    public String requireAvailable(String email) throws IOException {
        String clean = normalize(email);
        if (!EMAIL.matcher(clean).matches() || isTooLong(clean)) {
            throw new ForumException("E-mail inválido.");
        }
        if (find(clean).isPresent()) {
            throw new ForumException("E-mail já cadastrado.");
        }
        return clean;
    }

    /**
     * Empty when the email or the password is wrong. Does not tell which one, not even by how long it
     * takes.
     */
    public Optional<User> signIn(String email, char[] password) throws IOException {
        String clean = normalize(email);
        Optional<User> user = isTooLong(clean) ? Optional.empty() : find(clean);
        boolean matches =
                password.length <= MAX_PASSWORD_LENGTH
                        && hasher.matches(
                                password, user.map(User::passwordHash).orElse(hashOfNobody));
        return matches ? user : Optional.empty();
    }

    public void changePassword(int userId, char[] current, char[] replacement) throws IOException {
        User user = user(userId);
        if (!hasher.matches(current, user.passwordHash())) {
            throw new ForumException("Senha atual incorreta.");
        }
        requireStrong(replacement);
        String hash = hasher.hash(replacement);
        // Reads the account again, as its reputation may have changed in the meantime.
        database.write(
                () -> {
                    database.updateUser(user(userId).withPasswordHash(hash));
                    return null;
                });
    }

    public User user(int userId) throws IOException {
        return database.read(() -> database.user(userId))
                .orElseThrow(() -> new ForumException("Esta pessoa não existe."));
    }

    public String nameOf(int userId) throws IOException {
        return user(userId).name();
    }

    private Optional<User> find(String cleanEmail) throws IOException {
        return database.read(() -> database.userByEmail(cleanEmail));
    }

    private static String normalize(String email) {
        return Texts.line(email).toLowerCase(Locale.ROOT);
    }

    private static boolean isTooLong(String email) {
        return email.getBytes(StandardCharsets.UTF_8).length > ForumDatabase.MAX_EMAIL_BYTES;
    }

    private static void requireStrong(char[] password) {
        if (password.length < MIN_PASSWORD_LENGTH) {
            throw new ForumException(
                    "A senha deve ter pelo menos " + MIN_PASSWORD_LENGTH + " caracteres.");
        }
        if (password.length > MAX_PASSWORD_LENGTH) {
            throw new ForumException(
                    "A senha passa de " + MAX_PASSWORD_LENGTH + " caracteres.");
        }
    }
}
