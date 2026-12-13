package com.qms.module.notification.service;

import com.qms.common.exception.AppException;
import com.qms.module.notification.entity.NotificationPref;
import com.qms.module.notification.entity.NotificationPref.Scope;
import com.qms.module.notification.repository.NotificationPrefRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Block #18 — in-app notification preference stewardship.
 *
 * Effective setting for (user, event) = USER row if present
 * (and not soft-deleted); else DEPT row for the user's department; else
 * default (muted = false). The actual notification producer calls
 * {@link #shouldNotify(Long, Long, String)} right before dispatch.
 */
@Service
@RequiredArgsConstructor
public class NotificationPrefService {

    private final NotificationPrefRepository repo;
    private final OrgSecurityService         orgSecurity;

    // ── Writes ──

    @Transactional
    public NotificationPref setUserPref(Long userId, String eventCode,
                                        boolean muted, LocalDateTime snoozeUntil) {
        return upsert(Scope.USER, userId, eventCode, muted, snoozeUntil);
    }

    @Transactional
    public NotificationPref setDeptPref(Long deptId, String eventCode,
                                        boolean muted, LocalDateTime snoozeUntil) {
        User me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        if (!orgSecurity.isSuperAdmin() && !orgSecurity.isCurrentUserHodOf(deptId)) {
            throw AppException.forbidden("Only the HOD of the department (or SUPER_ADMIN) can set dept defaults.");
        }
        return upsert(Scope.DEPT, deptId, eventCode, muted, snoozeUntil);
    }

    private NotificationPref upsert(Scope scope, Long scopeId, String eventCode,
                                    boolean muted, LocalDateTime snooze) {
        NotificationPref row = repo.findByScopeAndScopeIdAndEventCodeAndIsDeletedFalse(
                        scope, scopeId, eventCode)
                .orElseGet(NotificationPref::new);
        row.setScope(scope);
        row.setScopeId(scopeId);
        row.setEventCode(eventCode);
        row.setMuted(muted);
        row.setSnoozedUntil(snooze);
        return repo.save(row);
    }

    // ── Reads ──

    @Transactional(readOnly = true)
    public List<NotificationPref> listForUser(Long userId) {
        return repo.findAllByScopeAndScopeIdAndIsDeletedFalse(Scope.USER, userId);
    }

    @Transactional(readOnly = true)
    public List<NotificationPref> listForDept(Long deptId) {
        return repo.findAllByScopeAndScopeIdAndIsDeletedFalse(Scope.DEPT, deptId);
    }

    /**
     * Resolution order: USER → DEPT → default (true). "muted" or "snoozed
     * until a future time" both suppress.
     */
    @Transactional(readOnly = true)
    public boolean shouldNotify(Long userId, Long deptId, String eventCode) {
        var user = repo.findByScopeAndScopeIdAndEventCodeAndIsDeletedFalse(Scope.USER, userId, eventCode);
        if (user.isPresent()) return !suppressed(user.get());
        if (deptId != null) {
            var dept = repo.findByScopeAndScopeIdAndEventCodeAndIsDeletedFalse(Scope.DEPT, deptId, eventCode);
            if (dept.isPresent()) return !suppressed(dept.get());
        }
        return true;
    }

    private static boolean suppressed(NotificationPref p) {
        if (p.isMuted()) return true;
        LocalDateTime s = p.getSnoozedUntil();
        return s != null && s.isAfter(LocalDateTime.now());
    }
}
