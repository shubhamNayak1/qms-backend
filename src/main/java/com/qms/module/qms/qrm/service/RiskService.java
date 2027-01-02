package com.qms.module.qms.qrm.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.qms.register.RegisterAccess;
import static com.qms.module.qms.register.RegisterAccess.required;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.qrm.entity.Risk;
import com.qms.module.qms.qrm.entity.RiskControl;
import com.qms.module.qms.qrm.entity.RiskReview;
import com.qms.module.qms.qrm.repository.RiskControlRepository;
import com.qms.module.qms.qrm.repository.RiskRepository;
import com.qms.module.qms.qrm.repository.RiskReviewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Phase 3 Block #3 — Quality Risk Management service.
 *
 * Writes always re-derive rpn + risk_level via RiskScoring so stored
 * values can never drift from the three score inputs. next_review_date
 * on the risk is stamped forward whenever a review row writes one.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RiskService {

    private static final DateTimeFormatter RN_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    private final com.qms.module.qms.common.service.RecordNumberGenerator numbers;
    private final RiskRepository        riskRepo;
    private final RiskControlRepository controlRepo;
    private final RiskReviewRepository  reviewRepo;
    private final OrgSecurityService    orgSecurity;
    private final RegisterAccess        registers;
    private final ApplicationEventPublisher events;

    /** A risk was scored high or critical. */
    public record Serious(Long riskId) {}

    // ── Risk CRUD ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Risk> list() {
        return riskRepo.findAllByIsDeletedFalseOrderByRpnDesc();
    }

    @Transactional(readOnly = true)
    public Risk get(Long id) {
        return riskRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Risk", id));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Risk", description = "Risk saved")
    @Transactional
    public Risk save(Risk req) {
        Risk row = req.getId() == null ? new Risk()
                : riskRepo.findByIdAndIsDeletedFalse(req.getId())
                        .orElseThrow(() -> AppException.notFound("Risk", req.getId()));

        if (row.getId() == null) {
            row.setRiskNumber(nextRiskNumber(LocalDate.now(ZoneIds.app())));
        }
        else {
            if (row.getStatus() == Risk.Status.CLOSED) throw AppException.badRequest("This risk is closed. Reopen it with a review first.");
            registers.before(row);
        }
        required(req.getTitle(), "Title");
        score(req.getSeverity(), "Severity"); score(req.getOccurrence(), "Occurrence"); score(req.getDetectability(), "Detectability");
        // Accepting and closing are decisions of a review.
        Risk.Status wanted = req.getStatus() == null ? row.getStatus() == null ? Risk.Status.OPEN : row.getStatus() : req.getStatus();
        if (wanted != row.getStatus() && wanted != Risk.Status.OPEN && wanted != Risk.Status.MITIGATING)
            throw AppException.badRequest("A risk is accepted or closed with a review.");
        row.setTitle(req.getTitle());
        row.setDescription(req.getDescription());
        row.setProcessArea(req.getProcessArea());
        row.setProductName(req.getProductName());
        row.setRiskSource(req.getRiskSource() == null ? Risk.RiskSource.INTERNAL : req.getRiskSource());
        boolean scored = row.getId() == null || !req.getSeverity().equals(row.getSeverity())
                || !req.getOccurrence().equals(row.getOccurrence()) || !req.getDetectability().equals(row.getDetectability());
        boolean seriousBefore = row.getId() != null && serious(row.getRpn());
        if (scored) row.setScoredById(registers.me().getId());
        // An accepted risk that turns out worse was not accepted at that level.
        if (scored && row.getStatus() == Risk.Status.ACCEPTED
                && serious(RiskScoring.rpn(req.getSeverity(), req.getOccurrence(), req.getDetectability())) && wanted == Risk.Status.ACCEPTED)
            wanted = Risk.Status.OPEN;
        row.setSeverity(req.getSeverity());
        row.setOccurrence(req.getOccurrence());
        row.setDetectability(req.getDetectability());
        row.setStatus(wanted);
        row.setOwnerId(req.getOwnerId());
        row.setOwnerName(req.getOwnerName());
        row.setDepartmentId(req.getDepartmentId());
        row.setSourceRecordType(req.getSourceRecordType());
        row.setSourceRecordId(req.getSourceRecordId());
        row.setReviewFrequencyMonths(req.getReviewFrequencyMonths());
        row.setNextReviewDate(req.getNextReviewDate() == null && req.getReviewFrequencyMonths() != null
                ? LocalDate.now(ZoneIds.app()).plusMonths(req.getReviewFrequencyMonths()) : req.getNextReviewDate());

        int rpn = RiskScoring.rpn(
                nvl(row.getSeverity()),
                nvl(row.getOccurrence()),
                nvl(row.getDetectability()));
        row.setRpn(rpn);
        row.setRiskLevel(RiskScoring.bandFor(rpn));
        row.setPeakRpn(Math.max(rpn, nvl(row.getPeakRpn())));

        Risk saved = riskRepo.saveAndFlush(row);
        if (serious(rpn) && !seriousBefore) events.publishEvent(new Serious(saved.getId()));
        return saved;
    }

    @Transactional
    public void delete(Long id) {
        Risk r = get(id);
        r.setIsDeleted(true);
        riskRepo.save(r);
    }

    // ── Controls ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<RiskControl> controls(Long riskId) {
        return controlRepo.findAllByRiskIdAndIsDeletedFalseOrderByIdAsc(riskId);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Risk", description = "Risk control saved", entityIdArgIndex = 0)
    @Transactional
    public RiskControl saveControl(Long riskId, RiskControl req) {
        Risk risk = get(riskId);
        if (risk.getStatus() == Risk.Status.CLOSED) throw AppException.badRequest("This risk is closed. Reopen it with a review first.");
        required(req.getDescription(), "Description");
        for (Integer v : new Integer[]{req.getPostSeverity(), req.getPostOccurrence(), req.getPostDetectability()}) if (v != null) score(v, "Each score");
        RiskControl row = req.getId() == null ? new RiskControl()
                : controlRepo.findById(req.getId())
                        .filter(c -> c.getRiskId().equals(riskId))
                        .orElseThrow(() -> AppException.notFound("RiskControl", req.getId()));
        row.setRiskId(riskId);
        row.setKind(req.getKind() == null ? RiskControl.Kind.EXISTING : req.getKind());
        row.setDescription(req.getDescription());
        row.setOwnerName(req.getOwnerName());
        row.setDue(req.getDue());
        row.setCompletedAt(req.getCompletedAt());
        row.setPostSeverity(req.getPostSeverity());
        row.setPostOccurrence(req.getPostOccurrence());
        row.setPostDetectability(req.getPostDetectability());

        if (req.getPostSeverity() != null && req.getPostOccurrence() != null && req.getPostDetectability() != null) {
            row.setPostRpn(RiskScoring.rpn(
                    req.getPostSeverity(), req.getPostOccurrence(), req.getPostDetectability()));
        }
        else row.setPostRpn(null);
        if (risk.getStatus() == Risk.Status.OPEN && row.getKind() != RiskControl.Kind.EXISTING) risk.setStatus(Risk.Status.MITIGATING);
        return controlRepo.save(row);
    }

    // ── Reviews ───────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<RiskReview> reviews(Long riskId) {
        return reviewRepo.findAllByRiskIdAndIsDeletedFalseOrderByReviewedAtDesc(riskId);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Risk", description = "Risk reviewed", entityIdArgIndex = 0)
    @Transactional
    public RiskReview postReview(Long riskId, RiskReview req) {
        Risk risk = get(riskId);
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        required(req.getNarrative(), "What was reviewed");
        RiskReview.Outcome outcome = required(req.getOutcome(), "Result of the review");
        boolean closed = risk.getStatus() == Risk.Status.CLOSED;
        if (closed != (outcome == RiskReview.Outcome.REOPENED) && (closed || risk.getStatus() != Risk.Status.ACCEPTED))
            throw AppException.badRequest(closed ? "This risk is closed. Only reopening is possible." : "Only a closed or accepted risk can be reopened.");
        if (outcome == RiskReview.Outcome.CLOSED && controls(riskId).stream()
                .anyMatch(c -> c.getKind() != RiskControl.Kind.EXISTING && c.getCompletedAt() == null))
            throw AppException.badRequest("Some measures are not done yet, so the risk can't be closed.");
        if (outcome == RiskReview.Outcome.CLOSED || outcome == RiskReview.Outcome.ACCEPTED) requireFitToDecide(risk, outcome, me);
        registers.before(risk);
        LocalDate next = req.getNextReviewDate() != null || risk.getReviewFrequencyMonths() == null || outcome == RiskReview.Outcome.CLOSED
                ? req.getNextReviewDate() : LocalDate.now(ZoneIds.app()).plusMonths(risk.getReviewFrequencyMonths());
        RiskReview row = RiskReview.builder()
                .riskId(riskId)
                .reviewedAt(ZoneIds.nowApp())
                .reviewedById(me.getId())
                .reviewedByName(me.getFullName())
                .outcome(outcome)
                .narrative(req.getNarrative())
                .nextReviewDate(next)
                .build();
        RiskReview saved = reviewRepo.save(row);

        if (next != null || outcome == RiskReview.Outcome.CLOSED) risk.setNextReviewDate(next);
        if (outcome == RiskReview.Outcome.CLOSED) risk.setStatus(Risk.Status.CLOSED);
        if (outcome == RiskReview.Outcome.ACCEPTED) risk.setStatus(Risk.Status.ACCEPTED);
        if (outcome == RiskReview.Outcome.REOPENED) risk.setStatus(Risk.Status.OPEN);
        riskRepo.save(risk);
        return saved;
    }

    private static boolean serious(Integer rpn) { return nvl(rpn) >= RiskScoring.SERIOUS; }

    /**
     * A high or critical risk is accepted or closed only after a measure has worked, and by somebody else than the
     * person who scored it or recorded its measures. Lowering the score does not avoid the second person.
     */
    private void requireFitToDecide(Risk risk, RiskReview.Outcome outcome, com.qms.module.user.entity.User me) {
        if (!serious(risk.getPeakRpn())) return;
        List<RiskControl> measures = controls(risk.getId()).stream().filter(c -> c.getKind() != RiskControl.Kind.EXISTING).toList();
        if (me.getId().equals(risk.getScoredById()) || me.getUsername().equals(risk.getCreatedBy())
                || measures.stream().anyMatch(c -> me.getUsername().equals(c.getCreatedBy()) || me.getUsername().equals(c.getUpdatedBy())))
            throw AppException.forbidden("You assessed this risk or recorded its measures. It is or was high, so someone else has to accept or close it.");
        if (!serious(risk.getRpn())) return;                                          // scored again after the measures
        String level = com.qms.common.util.CodeWords.of(risk.getRiskLevel()).toLowerCase();
        RiskControl last = measures.stream().filter(c -> c.getCompletedAt() != null && c.getPostRpn() != null)
                .max(java.util.Comparator.comparing(RiskControl::getCompletedAt).thenComparing(RiskControl::getId)).orElse(null);
        if (last == null || measures.stream().anyMatch(c -> c.getCompletedAt() == null))
            throw AppException.badRequest("This risk is " + level + ". It needs a measure first, done and with the scores after it; no measure may be open.");
        Risk.RiskLevel left = RiskScoring.bandFor(last.getPostRpn());
        if (left == Risk.RiskLevel.CRITICAL || (left == Risk.RiskLevel.HIGH && outcome == RiskReview.Outcome.CLOSED))
            throw AppException.badRequest("After the last measure the risk is still " + com.qms.common.util.CodeWords.of(left).toLowerCase() + " (RPN " + last.getPostRpn() + "). "
                    + (left == Risk.RiskLevel.CRITICAL ? "It needs more measures." : "It can be accepted with the reason, or needs more measures before it is closed."));
    }

    // ── Closure status (Phase 4 Stage 10F) ──

    /**
     * Returns a derived closure state so the UI stops showing "pending from
     * QA" for every MITIGATING risk. The real waiter depends on whether
     * any mitigation is still open:
     *
     *   CLOSED           — status = CLOSED
     *   ACCEPTED         — status = ACCEPTED (register entry, no action)
     *   MITIGATION_OPEN  — one or more controls with completed_at IS NULL
     *   PENDING_REVIEW   — all controls done but no CLOSED review yet
     *   OPEN             — status = OPEN with no controls yet
     *
     * The ``pendingWith`` field names the owner so the FE can show
     * "Waiting on: &lt;name&gt;". For PENDING_REVIEW it falls back to the
     * risk's ownerName (QA by convention); for MITIGATION_OPEN it picks
     * the oldest open control's owner_name.
     */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> closureStatus(Long riskId) {
        Risk risk = get(riskId);
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("riskId", riskId);
        out.put("storedStatus", risk.getStatus() == null ? null : risk.getStatus().name());
        out.put("riskLevel", risk.getRiskLevel() == null ? null : risk.getRiskLevel().name());

        if (risk.getStatus() == Risk.Status.CLOSED) {
            out.put("derivedStatus", "CLOSED");
            out.put("pendingWith", null);
            return out;
        }
        if (risk.getStatus() == Risk.Status.ACCEPTED) {
            out.put("derivedStatus", "ACCEPTED");
            out.put("pendingWith", risk.getOwnerName());
            return out;
        }

        List<RiskControl> ctrls = controlRepo.findAllByRiskIdAndIsDeletedFalseOrderByIdAsc(riskId);
        RiskControl oldestOpen = ctrls.stream()
                .filter(c -> c.getCompletedAt() == null)
                .findFirst().orElse(null);

        if (oldestOpen != null) {
            out.put("derivedStatus", "MITIGATION_OPEN");
            out.put("pendingWith", oldestOpen.getOwnerName());
            out.put("pendingControlId", oldestOpen.getId());
            return out;
        }

        if (!ctrls.isEmpty()) {
            out.put("derivedStatus", "PENDING_REVIEW");
            out.put("pendingWith", risk.getOwnerName()); // QA / risk owner
            return out;
        }

        out.put("derivedStatus", "OPEN");
        out.put("pendingWith", risk.getOwnerName());
        return out;
    }

    // ── Helpers ──

    private String nextRiskNumber(LocalDate today) {
        String prefix = "RISK-" + RN_FMT.format(today) + "-";
        numbers.oneAtATime("risk");
        long seq = riskRepo.countByRiskNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }

    private static void score(Integer v, String label) {
        if (v == null || v < 1 || v > 5) throw AppException.badRequest(label + " must be between 1 and 5.");
    }

    private static int nvl(Integer v) { return v == null ? 1 : v; }
}
