package forum.service;

import forum.data.ForumDatabase;
import forum.domain.User;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Sign-up, sign-in and passwords. */
public final class AccountService {

    public static final int MIN_PASSWORD_LENGTH = 8;

    private static final int MAX_NAME_LENGTH = 100;
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+");

    private final ForumDatabase database;
    private final PasswordHasher hasher;

    public AccountService(ForumDatabase database, PasswordHasher hasher) {
        this.database = database;
        this.hasher = hasher;
    }

    public User register(String name, String email, char[] password) throws IOException {
        String cleanEmail = requireAvailable(email);
        String cleanName = Texts.required(name, "Informe o nome.");
        if (cleanName.length() > MAX_NAME_LENGTH) {
            throw new ForumException("O nome passa de " + MAX_NAME_LENGTH + " caracteres.");
        }
        requireStrong(password);
        return database.addUser(new User(0, cleanName, cleanEmail, hasher.hash(password)));
    }

    /** Checks an email before asking for the rest of the sign-up, and returns it normalized. */
    public String requireAvailable(String email) throws IOException {
        String clean = normalize(email);
        if (!EMAIL.matcher(clean).matches()
                || isTooLong(clean)) {
            throw new ForumException("E-mail inválido.");
        }
        if (database.userByEmail(clean).isPresent()) {
            throw new ForumException("E-mail já cadastrado.");
        }
        return clean;
    }

    /** Empty when the email or the password is wrong, without telling which one. */
    public Optional<User> signIn(String email, char[] password) throws IOException {
        String clean = normalize(email);
        if (isTooLong(clean)) {
            return Optional.empty();
        }
        return database.userByEmail(clean).filter(u -> hasher.matches(password, u.passwordHash()));
    }

    public void changePassword(int userId, char[] current, char[] replacement) throws IOException {
        User user = database.user(userId);
        if (!hasher.matches(current, user.passwordHash())) {
            throw new ForumException("Senha atual incorreta.");
        }
        requireStrong(replacement);
        database.updateUser(user.withPasswordHash(hasher.hash(replacement)));
    }

    public String nameOf(int userId) throws IOException {
        return database.user(userId).name();
    }

    private static String normalize(String email) {
        return Texts.clean(email).toLowerCase(Locale.ROOT);
    }

    private static boolean isTooLong(String email) {
        return email.getBytes(StandardCharsets.UTF_8).length > ForumDatabase.MAX_EMAIL_BYTES;
    }

    private static void requireStrong(char[] password) {
        if (password.length < MIN_PASSWORD_LENGTH) {
            throw new ForumException(
                    "A senha deve ter pelo menos " + MIN_PASSWORD_LENGTH + " caracteres.");
        }
    }
}
