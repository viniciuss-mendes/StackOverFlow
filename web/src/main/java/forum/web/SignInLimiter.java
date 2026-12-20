package forum.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Stops whoever tries one password after another. After some failures in a row, an address has to wait
 * before it tries the same account again. Counting the address too keeps a stranger from locking the
 * owner of the account out.
 */
final class SignInLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration WAIT = Duration.ofMinutes(5);

    /** More than this many at once looks like an attack, and the oldest do not matter then. */
    private static final int MAX_TRACKED = 10_000;

    private record Key(String address, String email) {}

    private record Failures(int count, Instant last) {}

    private final Map<Key, Failures> failures = new HashMap<>();
    private final Clock clock;

    SignInLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts an attempt before its password is checked, so that many at the same time do not get past
     * the limit.
     *
     * @return whether the attempt may go on
     */
    synchronized boolean tryAcquire(String address, String email) {
        Instant now = clock.instant();
        Key key = key(address, email);
        Failures previous = failures.get(key);
        boolean expired = previous == null || previous.last.plus(WAIT).isBefore(now);
        if (!expired && previous.count >= MAX_FAILURES) {
            return false;
        }
        if (failures.size() >= MAX_TRACKED) {
            failures.values().removeIf(f -> f.last.plus(WAIT).isBefore(now));
            if (failures.size() >= MAX_TRACKED) {
                failures.clear();
            }
        }
        failures.put(key, new Failures(expired ? 1 : previous.count + 1, now));
        return true;
    }

    synchronized void succeeded(String address, String email) {
        failures.remove(key(address, email));
    }

    private static Key key(String address, String email) {
        return new Key(address, email.strip().toLowerCase(Locale.ROOT));
    }
}
