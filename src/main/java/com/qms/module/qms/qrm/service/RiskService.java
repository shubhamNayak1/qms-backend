package com.qms.module.qms.qrm.service;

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

    private final RiskRepository        riskRepo;
    private final RiskControlRepository controlRepo;
    private final RiskReviewRepository  reviewRepo;
    private final OrgSecurityService    orgSecurity;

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

    @Transactional
    public Risk save(Risk req) {
        Risk row = req.getId() == null ? new Risk()
                : riskRepo.findByIdAndIsDeletedFalse(req.getId())
                        .orElseThrow(() -> AppException.notFound("Risk", req.getId()));

        if (row.getId() == null) {
            row.setRiskNumber(nextRiskNumber(LocalDate.now(ZoneIds.app())));
        }
        row.setTitle(req.getTitle());
        row.setDescription(req.getDescription());
        row.setProcessArea(req.getProcessArea());
        row.setProductName(req.getProductName());
        row.setRiskSource(req.getRiskSource() == null ? Risk.RiskSource.INTERNAL : req.getRiskSource());
        row.setSeverity(req.getSeverity());
        row.setOccurrence(req.getOccurrence());
        row.setDetectability(req.getDetectability());
        row.setStatus(req.getStatus() == null ? Risk.Status.OPEN : req.getStatus());
        row.setOwnerId(req.getOwnerId());
        row.setOwnerName(req.getOwnerName());
        row.setDepartmentId(req.getDepartmentId());
        row.setSourceRecordType(req.getSourceRecordType());
        row.setSourceRecordId(req.getSourceRecordId());
        row.setReviewFrequencyMonths(req.getReviewFrequencyMonths());
        row.setNextReviewDate(req.getNextReviewDate());

        int rpn = RiskScoring.rpn(
                nvl(row.getSeverity()),
                nvl(row.getOccurrence()),
                nvl(row.getDetectability()));
        row.setRpn(rpn);
        row.setRiskLevel(RiskScoring.bandFor(rpn));

        return riskRepo.save(row);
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

    @Transactional
    public RiskControl saveControl(Long riskId, RiskControl req) {
        get(riskId); // existence guard
        RiskControl row = req.getId() == null ? new RiskControl()
                : controlRepo.findById(req.getId())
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
        return controlRepo.save(row);
    }

    // ── Reviews ───────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<RiskReview> reviews(Long riskId) {
        return reviewRepo.findAllByRiskIdAndIsDeletedFalseOrderByReviewedAtDesc(riskId);
    }

    @Transactional
    public RiskReview postReview(Long riskId, RiskReview req) {
        Risk risk = get(riskId);
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        RiskReview row = RiskReview.builder()
                .riskId(riskId)
                .reviewedAt(ZoneIds.nowApp())
                .reviewedById(me.getId())
                .reviewedByName(me.getFullName())
                .outcome(req.getOutcome() == null ? RiskReview.Outcome.UNCHANGED : req.getOutcome())
                .narrative(req.getNarrative())
                .nextReviewDate(req.getNextReviewDate())
                .build();
        RiskReview saved = reviewRepo.save(row);

        if (req.getNextReviewDate() != null) risk.setNextReviewDate(req.getNextReviewDate());
        if (saved.getOutcome() == RiskReview.Outcome.CLOSED) risk.setStatus(Risk.Status.CLOSED);
        riskRepo.save(risk);
        return saved;
    }

    // ── Helpers ──

    private String nextRiskNumber(LocalDate today) {
        String prefix = "RISK-" + RN_FMT.format(today) + "-";
        long seq = riskRepo.countByRiskNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }

    private static int nvl(Integer v) { return v == null ? 1 : v; }
}
