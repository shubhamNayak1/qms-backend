package com.qms.module.user.service;

import com.qms.common.util.ZoneIds;
import com.qms.module.user.entity.UserSession;
import com.qms.module.user.repository.UserSessionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    @Value("${security.session.ttl-hours:12}")
    private int ttlHours;

    @Transactional
    public UserSession open(Long userId, String deviceLabel, String ip, String ua) {
        LocalDateTime now = ZoneIds.nowApp();
        UserSession s = UserSession.builder()
                .userId(userId)
                .sessionKey(UUID.randomUUID().toString())
                .deviceLabel(deviceLabel)
                .ipAddress(ip)
                .userAgent(ua)
                .createdAtTs(now)
                .lastSeenAt(now)
                .expiresAt(now.plusHours(ttlHours))
                .build();
        s = repo.save(s);
        enforceConcurrentLimit(userId);
        return s;
    }

    @Transactional
    public void touch(String sessionKey) {
        repo.findBySessionKey(sessionKey).ifPresent(s -> {
            s.setLastSeenAt(ZoneIds.nowApp());
            repo.save(s);
        });
    }

    @Transactional(readOnly = true)
    public List<UserSession> activeFor(Long userId) {
        return repo.findActiveByUser(userId);
    }

    @Transactional(readOnly = true)
    public List<UserSession> allFor(Long userId) {
        return repo.findAllByUserIdAndIsDeletedFalseOrderByLastSeenAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public List<UserSession> allActive() {
        return repo.findAllByIsDeletedFalseAndRevokedAtIsNullOrderByLastSeenAtDesc();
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

    /** Admin "sign-out-everywhere" for one user. */
    @Transactional
    public int revokeAllForUser(Long userId, String reason) {
        List<UserSession> active = repo.findActiveByUser(userId);
        LocalDateTime now = ZoneIds.nowApp();
        for (UserSession s : active) {
            s.setRevokedAt(now);
            s.setRevokedReason(reason);
        }
        repo.saveAll(active);
        return active.size();
    }

    /** True iff the JWT's jti still points at a live, non-revoked, non-expired session. */
    @Transactional(readOnly = true)
    public boolean isLive(String sessionKey) {
        return repo.findBySessionKey(sessionKey)
                .map(s -> s.getRevokedAt() == null && s.getExpiresAt().isAfter(ZoneIds.nowApp()))
                .orElse(false);
    }

    private void enforceConcurrentLimit(Long userId) {
        List<UserSession> active = repo.findActiveByUser(userId);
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
