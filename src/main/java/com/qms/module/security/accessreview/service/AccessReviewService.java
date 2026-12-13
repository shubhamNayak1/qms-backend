package com.qms.module.security.accessreview.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.accessreview.entity.AccessReviewCycle;
import com.qms.module.security.accessreview.entity.AccessReviewCycle.Status;
import com.qms.module.security.accessreview.entity.AccessReviewLine;
import com.qms.module.security.accessreview.entity.AccessReviewLine.Verdict;
import com.qms.module.security.accessreview.repository.AccessReviewCycleRepository;
import com.qms.module.security.accessreview.repository.AccessReviewLineRepository;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 4 Block #5 — Periodic Access Review.
 *
 * Admin opens a cycle; the service materialises one line per (user, role)
 * in scope. Reviewers attest each line APPROVED / REVOKE / MODIFY with a
 * free-text comment. Closing a cycle marks it CLOSED and returns summary
 * counts. REVOKE actions are not auto-applied here — the summary feeds the
 * follow-up ticket flow owned by the admin UI.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccessReviewService {

    private final AccessReviewCycleRepository cycles;
    private final AccessReviewLineRepository  lines;
    private final UserRepository              users;
    private final OrgSecurityService          orgSecurity;

    // Cycle CRUD ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<AccessReviewCycle> listCycles() {
        return cycles.findAllByIsDeletedFalseOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public AccessReviewCycle getCycle(Long id) {
        return cycles.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("AccessReviewCycle", id));
    }

    @Transactional
    public AccessReviewCycle createCycle(AccessReviewCycle req) {
        if (req.getCode() == null || req.getTitle() == null) {
            throw AppException.badRequest("code and title are required.");
        }
        if (cycles.findByCodeAndIsDeletedFalse(req.getCode()).isPresent()) {
            throw AppException.badRequest("Cycle code already exists: " + req.getCode());
        }
        req.setId(null);
        req.setStatus(Status.DRAFT);
        return cycles.save(req);
    }

    // Open / generate lines ────────────────────────────────────

    @Transactional
    public AccessReviewCycle openCycle(Long cycleId) {
        AccessReviewCycle c = getCycle(cycleId);
        if (c.getStatus() != Status.DRAFT) {
            throw AppException.badRequest("Only DRAFT cycles can be opened.");
        }

        int generated = 0;
        for (User u : users.findAll()) {
            if (!Boolean.TRUE.equals(u.getIsActive())) continue;
            for (Role r : u.getRoles()) {
                AccessReviewLine line = AccessReviewLine.builder()
                        .cycleId(cycleId)
                        .userId(u.getId())
                        .roleId(r.getId())
                        .verdict(Verdict.PENDING)
                        .build();
                lines.save(line);
                generated++;
            }
        }
        c.setStatus(Status.OPEN);
        c.setOpenedAt(LocalDateTime.now());
        log.info("access-review cycle#{} opened — {} lines generated", c.getId(), generated);
        return cycles.save(c);
    }

    @Transactional
    public AccessReviewCycle closeCycle(Long cycleId) {
        AccessReviewCycle c = getCycle(cycleId);
        if (c.getStatus() != Status.OPEN) {
            throw AppException.badRequest("Only OPEN cycles can be closed.");
        }
        c.setStatus(Status.CLOSED);
        c.setClosedAt(LocalDateTime.now());
        return cycles.save(c);
    }

    // Lines ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<AccessReviewLine> linesFor(Long cycleId) {
        return lines.findAllByCycleIdAndIsDeletedFalseOrderByUserIdAsc(cycleId);
    }

    @Transactional(readOnly = true)
    public List<AccessReviewLine> pendingForReviewer(Long reviewerId) {
        return lines.findAllByReviewerIdAndVerdictAndIsDeletedFalseOrderByCycleIdDesc(
                reviewerId, Verdict.PENDING);
    }

    @Transactional
    public AccessReviewLine attest(Long lineId, Verdict verdict, String comment) {
        if (verdict == null || verdict == Verdict.PENDING) {
            throw AppException.badRequest("verdict must be APPROVED, REVOKE or MODIFY.");
        }
        AccessReviewLine line = lines.findByIdAndIsDeletedFalse(lineId)
                .orElseThrow(() -> AppException.notFound("AccessReviewLine", lineId));

        AccessReviewCycle c = getCycle(line.getCycleId());
        if (c.getStatus() != Status.OPEN) {
            throw AppException.badRequest("Cycle is not OPEN — cannot attest.");
        }
        Long me = orgSecurity.currentUser().map(User::getId)
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        line.setReviewerId(me);
        line.setVerdict(verdict);
        line.setComment(comment);
        line.setReviewedAt(LocalDateTime.now());
        return lines.save(line);
    }

    @Transactional(readOnly = true)
    public Map<String, Long> summary(Long cycleId) {
        return Map.of(
                "total",     lines.countByCycleIdAndIsDeletedFalse(cycleId),
                "pending",   lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.PENDING),
                "approved",  lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.APPROVED),
                "revoke",    lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.REVOKE),
                "modify",    lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.MODIFY)
        );
    }
}
