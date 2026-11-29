package com.bookworm.service;

import static org.junit.jupiter.api.Assertions.*;

import com.bookworm.exception.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class LoginRateLimiterTest {
    /** Clock the test can move forward. */
    private static class TestClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T10:00:00Z");

        void advance(Duration d) { now = now.plus(d); }

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private TestClock clock;
    private LoginRateLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new TestClock();
        limiter = new LoginRateLimiter(3, 5, Duration.ofMinutes(15), clock);
    }

    private void fail(String email, String ip, int times) {
        for (int i = 0; i < times; i++) {
            limiter.checkAllowed(email, ip);
            limiter.recordFailure(email, ip);
        }
    }

    @Test
    void allowedBeforeLimitIsReached() {
        fail("a@x.com", "1.1.1.1", 2);
        assertDoesNotThrow(() -> limiter.checkAllowed("a@x.com", "1.1.1.1"));
    }

    @Test
    void lockedAfterMaxFailures() {
        fail("a@x.com", "1.1.1.1", 3);
        ApiException e = assertThrows(ApiException.class, () -> limiter.checkAllowed("a@x.com", "1.1.1.1"));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, e.getStatus());
    }

    @Test
    void emailMatchIsCaseAndSpaceInsensitive() {
        fail("A@X.com", "1.1.1.1", 3);
        assertThrows(ApiException.class, () -> limiter.checkAllowed(" a@x.com ", "1.1.1.1"));
    }

    @Test
    void unlocksAfterLockoutPeriod() {
        fail("a@x.com", "1.1.1.1", 3);
        clock.advance(Duration.ofMinutes(16));
        assertDoesNotThrow(() -> limiter.checkAllowed("a@x.com", "1.1.1.1"));
    }

    @Test
    void stillLockedBeforeLockoutPeriodEnds() {
        fail("a@x.com", "1.1.1.1", 3);
        clock.advance(Duration.ofMinutes(10));
        assertThrows(ApiException.class, () -> limiter.checkAllowed("a@x.com", "1.1.1.1"));
    }

    @Test
    void successResetsTheCounter() {
        fail("a@x.com", "1.1.1.1", 2);
        limiter.recordSuccess("a@x.com", "1.1.1.1");
        fail("a@x.com", "1.1.1.1", 2);
        assertDoesNotThrow(() -> limiter.checkAllowed("a@x.com", "1.1.1.1"));
    }

    @Test
    void attackerCannotLockOutTheRealOwnerFromAnotherIp() {
        fail("victim@x.com", "6.6.6.6", 3);
        assertThrows(ApiException.class, () -> limiter.checkAllowed("victim@x.com", "6.6.6.6"));
        assertDoesNotThrow(() -> limiter.checkAllowed("victim@x.com", "2.2.2.2"));
    }

    @Test
    void oneIpTryingManyAccountsGetsLocked() {
        for (int i = 0; i < 5; i++) {
            String email = "user" + i + "@x.com";
            limiter.checkAllowed(email, "6.6.6.6");
            limiter.recordFailure(email, "6.6.6.6");
        }
        assertThrows(ApiException.class, () -> limiter.checkAllowed("fresh@x.com", "6.6.6.6"));
        assertDoesNotThrow(() -> limiter.checkAllowed("fresh@x.com", "2.2.2.2"));
    }

    @Test
    void oldFailuresExpireWithoutALockout() {
        fail("a@x.com", "1.1.1.1", 2);
        clock.advance(Duration.ofMinutes(16));
        fail("a@x.com", "1.1.1.1", 2); // counter restarted, so still under the limit of 3
        assertDoesNotThrow(() -> limiter.checkAllowed("a@x.com", "1.1.1.1"));
    }
}
