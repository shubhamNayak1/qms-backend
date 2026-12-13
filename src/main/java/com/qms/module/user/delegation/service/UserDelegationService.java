package com.qms.module.user.delegation.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.delegation.entity.UserDelegation;
import com.qms.module.user.delegation.entity.UserDelegation.Scope;
import com.qms.module.user.delegation.entity.UserDelegation.Status;
import com.qms.module.user.delegation.repository.UserDelegationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Phase 4 Stage 4 Block #2 — Out-of-Office / Delegate.
 *
 * Writes go through this bean so the lifecycle (SCHEDULED → ACTIVE →
 * EXPIRED, or → REVOKED) is enforced and overlap guards hold. Reads
 * expose {@link #activeDelegateFor(Long, Scope)} for the task router,
 * approval resolver and workflow engine.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserDelegationService {

    private final UserDelegationRepository repo;
    private final OrgSecurityService       orgSecurity;

    @Transactional(readOnly = true)
    public UserDelegation get(Long id) {
        return repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("UserDelegation", id));
    }

    @Transactional(readOnly = true)
    public List<UserDelegation> listOutgoing(Long grantorId) {
        return repo.findAllByGrantorIdAndIsDeletedFalseOrderByStartAtDesc(grantorId);
    }

    @Transactional(readOnly = true)
    public List<UserDelegation> listIncoming(Long delegateId) {
        return repo.findAllByDelegateIdAndIsDeletedFalseOrderByStartAtDesc(delegateId);
    }

    /**
     * Who should act for the grantor right now at the given scope?
     * Returns empty if no delegation is live.
     */
    @Transactional(readOnly = true)
    public Optional<Long> activeDelegateFor(Long grantorId, Scope wanted) {
        return repo.findActiveForGrantor(grantorId, Status.ACTIVE, LocalDateTime.now()).stream()
                .filter(d -> d.getScope() == Scope.ALL || d.getScope() == wanted)
                .map(UserDelegation::getDelegateId)
                .findFirst();
    }

    @Transactional
    public UserDelegation create(UserDelegation req) {
        Long grantor = orgSecurity.currentUser()
                .map(u -> u.getId())
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        if (req.getDelegateId() == null) throw AppException.badRequest("delegateId is required.");
        if (grantor.equals(req.getDelegateId())) {
            throw AppException.badRequest("Cannot delegate to yourself.");
        }
        if (req.getStartAt() == null || req.getEndAt() == null) {
            throw AppException.badRequest("startAt and endAt are required.");
        }
        if (!req.getEndAt().isAfter(req.getStartAt())) {
            throw AppException.badRequest("endAt must be after startAt.");
        }
        Scope scope = req.getScope() == null ? Scope.ALL : req.getScope();
        if (repo.countOverlapping(grantor, scope,
                java.util.List.of(Status.SCHEDULED, Status.ACTIVE),
                req.getStartAt(), req.getEndAt()) > 0) {
            throw AppException.badRequest(
                    "A live delegation already covers this window for the same scope.");
        }

        UserDelegation row = UserDelegation.builder()
                .grantorId(grantor)
                .delegateId(req.getDelegateId())
                .startAt(req.getStartAt())
                .endAt(req.getEndAt())
                .scope(scope)
                .reason(req.getReason())
                .status(req.getStartAt().isAfter(LocalDateTime.now())
                        ? Status.SCHEDULED : Status.ACTIVE)
                .build();
        UserDelegation saved = repo.save(row);
        log.info("delegation#{} created: grantor={} delegate={} scope={} window=[{} .. {}]",
                saved.getId(), grantor, saved.getDelegateId(), scope,
                saved.getStartAt(), saved.getEndAt());
        return saved;
    }

    @Transactional
    public UserDelegation revoke(Long id) {
        UserDelegation row = get(id);
        Long me = orgSecurity.currentUser().map(u -> u.getId()).orElse(null);
        if (me == null) throw AppException.forbidden("Not authenticated.");
        if (!orgSecurity.isSuperAdmin() && !me.equals(row.getGrantorId())) {
            throw AppException.forbidden("Only the grantor or an admin can revoke.");
        }
        if (row.getStatus() == Status.EXPIRED || row.getStatus() == Status.REVOKED) {
            throw AppException.badRequest("Delegation is not revokable in status " + row.getStatus());
        }
        row.setStatus(Status.REVOKED);
        row.setRevokedAt(LocalDateTime.now());
        row.setRevokedBy(me);
        log.info("delegation#{} revoked by user#{}", row.getId(), me);
        return repo.save(row);
    }

    /**
     * Sweep run by the scheduler: promote SCHEDULED → ACTIVE once startAt
     * passes, and ACTIVE → EXPIRED once endAt passes. Idempotent — repeated
     * invocations are cheap and side-effect-free past the first.
     */
    @Transactional
    public int runLifecycleSweep() {
        LocalDateTime now = LocalDateTime.now();
        int n = 0;
        for (UserDelegation d : repo.findDueTransitions(Status.SCHEDULED, Status.ACTIVE, now)) {
            if (d.getStatus() == Status.SCHEDULED && !d.getStartAt().isAfter(now)) {
                d.setStatus(Status.ACTIVE);
                repo.save(d);
                n++;
            } else if (d.getStatus() == Status.ACTIVE && !d.getEndAt().isAfter(now)) {
                d.setStatus(Status.EXPIRED);
                repo.save(d);
                n++;
            }
        }
        if (n > 0) log.info("delegation lifecycle sweep: {} transitions", n);
        return n;
    }
}
