package com.bookworm.service;

import com.bookworm.dto.Dtos.*;
import com.bookworm.exception.ApiException;
import com.bookworm.model.User;
import com.bookworm.repository.UserRepository;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Registration, login and opaque bearer-token sessions.
 * Tokens are kept in memory, so they are invalidated on restart (fine for this capstone).
 * Each token expires after {@code bookworm.session-ttl-minutes} of inactivity; every authenticated
 * request pushes the expiry forward again.
 */
@Service
public class AuthService {
    private record Session(Long userId, Instant expiresAt) {}

    private final UserRepository users;
    private final LoginRateLimiter limiter;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Duration sessionTtl;

    public AuthService(UserRepository users, LoginRateLimiter limiter,
                       @Value("${bookworm.session-ttl-minutes}") long sessionTtlMinutes) {
        this.users = users;
        this.limiter = limiter;
        this.sessionTtl = Duration.ofMinutes(sessionTtlMinutes);
    }

    public AuthResponse register(RegisterRequest r) {
        if (users.findByEmailIgnoreCase(r.email()).isPresent()) {
            throw ApiException.conflict("Email already registered");
        }
        User u = new User();
        u.setName(r.name().trim());
        u.setEmail(r.email().trim().toLowerCase());
        u.setPasswordHash(encoder.encode(r.password()));
        u.setGiftPoints(100); // welcome bonus
        users.save(u);
        return new AuthResponse(newSession(u), UserDto.of(u));
    }

    public AuthResponse login(LoginRequest r, String clientIp) {
        limiter.checkAllowed(r.email(), clientIp);
        Optional<User> found = users.findByEmailIgnoreCase(r.email().trim())
                .filter(x -> encoder.matches(r.password(), x.getPasswordHash()));
        if (found.isEmpty()) {
            limiter.recordFailure(r.email(), clientIp);
            throw ApiException.unauthorized("Invalid email or password");
        }
        limiter.recordSuccess(r.email(), clientIp);
        User u = found.get();
        return new AuthResponse(newSession(u), UserDto.of(u));
    }

    public void logout(String token) {
        if (token != null) sessions.remove(token);
    }

    public Optional<User> userForToken(String token) {
        if (token == null) return Optional.empty();
        Session s = sessions.get(token);
        if (s == null) return Optional.empty();
        Instant now = Instant.now();
        if (!s.expiresAt().isAfter(now)) {
            sessions.remove(token);
            return Optional.empty();
        }
        // Sliding expiry; replace() only succeeds if the session still exists (not logged out meanwhile).
        sessions.replace(token, s, new Session(s.userId(), now.plus(sessionTtl)));
        return users.findById(s.userId());
    }

    private String newSession(User u) {
        Instant now = Instant.now();
        sessions.values().removeIf(s -> !s.expiresAt().isAfter(now)); // purge expired sessions
        byte[] b = new byte[32];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        sessions.put(token, new Session(u.getId(), now.plus(sessionTtl)));
        return token;
    }
}
