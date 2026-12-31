package com.qms.module.user.service;

import com.qms.common.util.ZoneIds;
import com.qms.module.security.settings.service.SecuritySettingsService;
import com.qms.module.user.entity.UserSession;
import com.qms.module.user.repository.UserSessionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Block #25 — user-session ledger.
 *
 * Every login opens a row; every authenticated request touches it; an
 * admin can list rows per user, revoke one, or revoke all. The JWT's jti
 * carries the session key so revocation here can fence later requests
 * without rotating signing keys. A concurrent limit (default 5) revokes
 * the oldest active session when the user starts a sixth.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserSessionService {

    private final UserSessionRepository repo;

    @Value("${security.session.concurrent-limit:5}")
    private int concurrentLimit;

    /** A session never lasts longer unused than the refresh token that can continue it. */
    @Value("${jwt.refresh-token-expiry-ms}")
    private long lifetimeMs;

    private final SecuritySettingsService settings;

    /**
     * The page signs an idle person out on the minute. This ends the session of a page that
     * was simply closed, a little later: a page in use only calls the server now and then.
     */
    private static final int SLACK_MINUTES = 5;

    private LocalDateTime endsUnused(LocalDateTime now) {
        Duration idle = Duration.ofMinutes(settings.getInt(SecuritySettingsService.K_SESSION_IDLE_MINUTES) + SLACK_MINUTES);
        Duration longest = Duration.ofMillis(lifetimeMs);
        return now.plus(idle.compareTo(longest) < 0 ? idle : longest);
    }

    /** Request attribute holding the session of the signed-in caller. */
    public static final String KEY = "qms.sessionKey";

    @Transactional
    public UserSession open(Long userId, String deviceLabel, String ip, String ua) {
        LocalDateTime now = ZoneIds.nowApp();
        UserSession s = UserSession.builder()
                .userId(userId)
                .sessionKey(UUID.randomUUID().toString())
                .refreshKey(UUID.randomUUID().toString())
                .deviceLabel(deviceLabel)
                .ipAddress(cut(ip, 64))
                .userAgent(cut(ua, 500))
                .createdAtTs(now)
                .lastSeenAt(now)
                .expiresAt(endsUnused(now))
                .build();
        s = repo.save(s);
        enforceConcurrentLimit(userId);
        return s;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    /** True while the session of a token may be used; notes at most once a minute that it was. */
    @Transactional
    public boolean use(String key) {
        UserSession s = key == null ? null : live(key);
        if (s == null) return false;
        LocalDateTime now = ZoneIds.nowApp();
        if (s.getLastSeenAt().isBefore(now.minusMinutes(1))) repo.touch(key, now, endsUnused(now));
        return true;
    }

    /**
     * Continues a session with a new refresh token and returns its key, or null when it
     * may not go on. A refresh token used a second time was copied: that ends the session.
     */
    @Transactional
    public String extend(String key, String refreshKey) {
        UserSession s = key == null ? null : live(key);
        if (s == null) return null;
        if (refreshKey == null || !refreshKey.equals(s.getRefreshKey())) {
            log.warn("Refresh token used twice, session {} of user {} ended", s.getId(), s.getUserId());
            revoke(s.getId(), "REFRESH_REUSED");
            return null;
        }
        LocalDateTime now = ZoneIds.nowApp();
        s.setRefreshKey(UUID.randomUUID().toString());
        s.setLastSeenAt(now);
        s.setExpiresAt(endsUnused(now));
        return s.getRefreshKey();
    }

    private UserSession live(String key) {
        return repo.findBySessionKey(key)
                .filter(s -> s.getRevokedAt() == null && s.getExpiresAt().isAfter(ZoneIds.nowApp()))
                .orElse(null);
    }

    /** The session of the request being handled, or null. */
    public static String currentKey() {
        var request = RequestContextHolder.getRequestAttributes();
        return request == null ? null : (String) request.getAttribute(KEY, RequestAttributes.SCOPE_REQUEST);
    }

    @Transactional(readOnly = true)
    public List<UserSession> activeFor(Long userId) {
        return repo.findActiveByUser(userId, ZoneIds.nowApp());
    }

    @Transactional(readOnly = true)
    public List<UserSession> allFor(Long userId) {
        return repo.findAllByUserIdAndIsDeletedFalseOrderByLastSeenAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public List<UserSession> allActive(boolean withSupport) {
        return repo.findAllActive(ZoneIds.nowApp(), withSupport);
    }

    @Transactional
    public void revoke(Long sessionId, String reason) {
        repo.findById(sessionId).ifPresent(s -> {
            if (s.getRevokedAt() == null) {
                s.setRevokedAt(ZoneIds.nowApp());
                s.setRevokedReason(reason);
                repo.save(s);
            }
        });
    }

    /** Ends the session of the request being handled. */
    @Transactional
    public void endCurrent(String reason) {
        String key = currentKey();
        if (key != null) repo.findBySessionKey(key).ifPresent(s -> revoke(s.getId(), reason));
    }

    /** Admin "sign-out-everywhere" for one user. */
    @Transactional
    public int revokeAllForUser(Long userId, String reason) {
        return revokeAllExcept(userId, null, reason);
    }

    /** Signs the user out everywhere but in the session given. */
    @Transactional
    public int revokeAllExcept(Long userId, String keep, String reason) {
        LocalDateTime now = ZoneIds.nowApp();
        List<UserSession> active = repo.findActiveByUser(userId, now).stream()
                .filter(s -> !s.getSessionKey().equals(keep)).toList();
        active.forEach(s -> { s.setRevokedAt(now); s.setRevokedReason(reason); });
        return repo.saveAll(active).size();
    }

    private void enforceConcurrentLimit(Long userId) {
        List<UserSession> active = repo.findActiveByUser(userId, ZoneIds.nowApp());
        int excess = active.size() - concurrentLimit;
        if (excess <= 0) return;
        // oldest first = tail of the list (query is DESC)
        LocalDateTime now = ZoneIds.nowApp();
        for (int i = active.size() - 1; i >= active.size() - excess; i--) {
            UserSession stale = active.get(i);
            stale.setRevokedAt(now);
            stale.setRevokedReason("CONCURRENT_LIMIT");
        }
        repo.saveAll(active.subList(active.size() - excess, active.size()));
        log.info("User {}: revoked {} session(s) over the concurrent limit of {}",
                userId, excess, concurrentLimit);
    }
}
