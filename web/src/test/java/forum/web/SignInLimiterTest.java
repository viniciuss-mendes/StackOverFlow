package forum.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class SignInLimiterTest {

    private Instant now = Instant.parse("2026-01-02T03:04:05Z");

    private final SignInLimiter limiter =
            new SignInLimiter(
                    new Clock() {
                        @Override
                        public Instant instant() {
                            return now;
                        }

                        @Override
                        public ZoneId getZone() {
                            return ZoneOffset.UTC;
                        }

                        @Override
                        public Clock withZone(ZoneId zone) {
                            return this;
                        }
                    });

    private void fail(String address, String email) {
        for (int i = 0; i < SignInLimiter.MAX_FAILURES; i++) {
            assertTrue(limiter.tryAcquire(address, email));
        }
    }

    @Test
    void blocksOneAddressOnOneAccountForAWhile() {
        fail("a", "ana@example.com");
        assertFalse(limiter.tryAcquire("a", " ANA@example.com"));
        assertTrue(limiter.tryAcquire("b", "ana@example.com"));
        assertTrue(limiter.tryAcquire("a", "bruno@example.com"));

        now = now.plus(SignInLimiter.WAIT).plusSeconds(1);
        assertTrue(limiter.tryAcquire("a", "ana@example.com"));
    }

    @Test
    void aRightPasswordForgetsTheFailures() {
        assertTrue(limiter.tryAcquire("a", "ana@example.com"));
        limiter.succeeded("a", "ana@example.com");
        fail("a", "ana@example.com");
    }
}
