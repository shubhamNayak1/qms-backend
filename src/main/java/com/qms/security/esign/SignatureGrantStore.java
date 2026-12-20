package com.qms.security.esign;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 21 CFR Part 11 — short-lived proof that the signed-in user has just
 * re-entered their password and given a reason ("signed") for a change.
 *
 * POST /api/v1/auth/e-sign verifies the password and issues a token here;
 * the change request that follows carries it in the X-ESign-Token header,
 * and {@link SignatureGateFilter} accepts the change only with a live token
 * that belongs to the same user. The reason travels with the token into the
 * audit trail of every entry the change writes.
 *
 * A token lives {@value #TTL_SECONDS} seconds so one signed UI action that
 * makes several calls (e.g. create then submit) needs one signature; the UI
 * drops the token as soon as that action ends. Held in memory: the backend
 * runs as a single instance.
 */
@Component
public class SignatureGrantStore {

    public static final int TTL_SECONDS = 120;

    public record Grant(Long userId, String username, String meaning, String reason, Instant expiresAt) {
        boolean live() { return Instant.now().isBefore(expiresAt); }
    }

    private final Map<String, Grant> grants = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public String issue(Long userId, String username, String meaning, String reason) {
        prune();
        byte[] b = new byte[24];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        grants.put(token, new Grant(userId, username, meaning, reason, Instant.now().plusSeconds(TTL_SECONDS)));
        return token;
    }

    /** The live grant for this token and user, if any. */
    public Optional<Grant> find(String token, Long userId) {
        if (token == null || token.isBlank() || userId == null) return Optional.empty();
        Grant g = grants.get(token);
        if (g == null) return Optional.empty();
        if (!g.live()) { grants.remove(token); return Optional.empty(); }
        return userId.equals(g.userId()) ? Optional.of(g) : Optional.empty();
    }

    private void prune() {
        if (grants.size() < 500) return;
        grants.entrySet().removeIf(e -> !e.getValue().live());
    }
}
