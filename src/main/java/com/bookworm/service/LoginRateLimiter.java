package com.bookworm.service;

import com.bookworm.exception.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Slows down password guessing on login. State is in memory, so it resets on restart
 * and is not shared between several instances.
 * <ul>
 *   <li>Per email + client IP: {@code max-attempts} failures lock that pair for {@code lockout-minutes}.
 *       The IP is part of the key so a stranger cannot lock the real owner out of their account.</li>
 *   <li>Per client IP: {@code max-attempts-per-ip} failures (across any emails) lock that IP, which
 *       stops one client from trying many accounts.</li>
 * </ul>
 * A locked client gets 429 even if the password is correct, so a lockout reveals nothing about the password.
 */
@Component
public class LoginRateLimiter {
    private record State(int failures, Instant lastFailure, Instant lockedUntil) {}

    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final int maxAttempts;
    private final int maxAttemptsPerIp;
    private final Duration lockout;
    private final Clock clock;

    @Autowired
    public LoginRateLimiter(@Value("${bookworm.login.max-attempts}") int maxAttempts,
                            @Value("${bookworm.login.max-attempts-per-ip}") int maxAttemptsPerIp,
                            @Value("${bookworm.login.lockout-minutes}") long lockoutMinutes) {
        this(maxAttempts, maxAttemptsPerIp, Duration.ofMinutes(lockoutMinutes), Clock.systemUTC());
    }

    LoginRateLimiter(int maxAttempts, int maxAttemptsPerIp, Duration lockout, Clock clock) {
        this.maxAttempts = maxAttempts;
        this.maxAttemptsPerIp = maxAttemptsPerIp;
        this.lockout = lockout;
        this.clock = clock;
    }

    /** Throws 429 if this email/IP pair, or the IP as a whole, is currently locked. */
    public void checkAllowed(String email, String ip) {
        Instant now = clock.instant();
        Instant until = later(lockedUntil(accountKey(email, ip), now), lockedUntil(ipKey(ip), now));
        if (until != null) {
            long minutes = Math.max(1, Duration.between(now, until).plusSeconds(59).toMinutes());
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many failed login attempts. Try again in " + minutes + " minute(s).");
        }
    }

    public void recordFailure(String email, String ip) {
        Instant now = clock.instant();
        states.values().removeIf(s -> isStale(s, now)); // drop old entries so the map cannot grow forever
        fail(accountKey(email, ip), maxAttempts, now);
        fail(ipKey(ip), maxAttemptsPerIp, now);
    }

    /** A successful login clears the email/IP counter. The per-IP counter is left to age out. */
    public void recordSuccess(String email, String ip) {
        states.remove(accountKey(email, ip));
    }

    private void fail(String key, int max, Instant now) {
        states.compute(key, (k, old) -> {
            int failures = old == null || isStale(old, now) ? 1 : old.failures() + 1;
            Instant lock = failures >= max ? now.plus(lockout) : null;
            return new State(failures, now, lock);
        });
    }

    private Instant lockedUntil(String key, Instant now) {
        State s = states.get(key);
        return s != null && s.lockedUntil() != null && s.lockedUntil().isAfter(now) ? s.lockedUntil() : null;
    }

    /** Counts that have not been touched for a full lockout period no longer matter. */
    private boolean isStale(State s, Instant now) {
        boolean locked = s.lockedUntil() != null && s.lockedUntil().isAfter(now);
        return !locked && !s.lastFailure().plus(lockout).isAfter(now);
    }

    private static Instant later(Instant a, Instant b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private static String accountKey(String email, String ip) {
        return "acct:" + email.trim().toLowerCase(Locale.ROOT) + "|" + ip;
    }

    private static String ipKey(String ip) {
        return "ip:" + ip;
    }
}
