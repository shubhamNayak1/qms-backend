package com.qms.module.qms.common.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.common.dto.request.QmsCapaAssessmentRequest;
import com.qms.module.qms.common.dto.request.QmsCapaAssessmentReviewRequest;
import com.qms.module.qms.common.dto.response.QmsCapaAssessmentResponse;
import com.qms.module.qms.common.entity.QmsCapaAssessment;
import com.qms.module.qms.common.repository.QmsCapaAssessmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages the post-closure CAPA effectiveness-assessment lifecycle.
 *
 * Three operations:
 *   • {@link #seed} — called by CapaService when Head QA closes a CAPA;
 *     creates one row per scheduled cycle and moves the CAPA to
 *     EFFECTIVENESS_PENDING (or stays at CLOSED when assessment_count == 0).
 *   • {@link #submit} — responsible-dept member fills a single cycle's
 *     observed-effectiveness narrative.
 *   • {@link #review} — QA Reviewer accepts or rejects a submitted cycle.
 *
 * The parent CAPA's status is auto-updated as cycles flow through:
 *   any row PENDING       → CAPA at EFFECTIVENESS_PENDING
 *   any row SUBMITTED     → CAPA at EFFECTIVENESS_REVIEW
 *   every row ACCEPTED    → CAPA at EFFECTIVENESS_VERIFIED (terminal)
 *   an accepted row that says "not effective" → stays at EFFECTIVENESS_REVIEW until a
 *     follow-up CAPA is raised, then EFFECTIVENESS_FAILED (terminal)
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QmsCapaAssessmentService {

    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale.ENGLISH);

    private final QmsCapaAssessmentRepository assessmentRepository;
    private final CapaRepository              capaRepository;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final OrgSecurityService          orgSecurity;
    // Phase 4 Stage 7H — EC 12-point questionnaire completeness gate.
    private final com.qms.module.qms.capa.ec.service.CapaEcService ecService;
    private final org.springframework.context.ApplicationEventPublisher events;

    public List<QmsCapaAssessmentResponse> list(Long capaId) {
        return assessmentRepository
                .findAllByCapaIdAndIsDeletedFalseOrderBySequenceNoAsc(capaId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Seeds the assessment cycle table when Head QA closes a CAPA. Idempotent
     * — if rows already exist for this CAPA, returns the existing list.
     */
    @Audited(action = AuditAction.CREATE, module = AuditModule.CAPA,
             entityType = "QmsCapaAssessment",
             description = "CAPA effectiveness-assessment cycles seeded at closure")
    @Transactional
    public List<QmsCapaAssessmentResponse> seed(Long capaId,
                                                 String frequency,
                                                 Integer count) {
        Capa capa = requireCapa(capaId);

        long existing = assessmentRepository.countByCapaIdAndIsDeletedFalse(capaId);
        if (existing > 0) {
            log.info("CAPA {} already has {} assessment rows; skipping seed.",
                    capa.getRecordNumber(), existing);
            return list(capaId);
        }
        if (count == null || count < 1) {
            // Mark assessment as not required and leave the CAPA at CLOSED.
            capa.setAssessmentSummaryStatus("NOT_REQUIRED");
            capaRepository.save(capa);
            return List.of();
        }

        List<QmsCapaAssessment> rows = new ArrayList<>();
        LocalDate baseDate = capa.getClosedDate() != null
                ? capa.getClosedDate()
                : LocalDate.now();
        boolean days = "DAYS_30_60_90".equalsIgnoreCase(frequency);
        if (days) count = 3;
        int monthGap = monthsForFrequency(frequency);

        for (int i = 1; i <= count; i++) {
            LocalDate due = days ? baseDate.plusDays(30L * i) : monthGap > 0 ? baseDate.plusMonths((long) i * monthGap) : null;
            QmsCapaAssessment row = QmsCapaAssessment.builder()
                    .capaId(capaId)
                    .sequenceNo(i)
                    .dueDate(due)
                    .status("PENDING")
                    .build();
            rows.add(assessmentRepository.save(row));
        }

        capa.setAssessmentFrequency(frequency);
        capa.setAssessmentCount(count);
        capa.setAssessmentSummaryStatus("IN_PROGRESS");
        capa.setStatus(QmsStatus.EFFECTIVENESS_PENDING);
        capaRepository.save(capa);

        log.info("Seeded {} effectiveness-assessment rows for CAPA {}",
                rows.size(), capa.getRecordNumber());
        return rows.stream().map(this::toResponse).toList();
    }

    /**
     * Responsible-dept member fills a single cycle row. Pushes the CAPA's
     * status into EFFECTIVENESS_REVIEW (someone needs to review).
     */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.CAPA,
             entityType = "QmsCapaAssessment", entityIdArgIndex = 0,
             description = "Responsible dept submitted a CAPA effectiveness cycle")
    @Transactional
    public QmsCapaAssessmentResponse submit(Long rowId, QmsCapaAssessmentRequest req) {
        QmsCapaAssessment row = requireRow(rowId);
        access.requireInDepartment(com.qms.common.enums.QmsRecordType.CAPA, com.qms.module.qms.common.access.QmsAction.DEPT_EFFECTIVENESS_SUBMIT,
                requireCapa(row.getCapaId()).getDepartmentId());
        if (!"PENDING".equalsIgnoreCase(row.getStatus())
            && !"REJECTED".equalsIgnoreCase(row.getStatus())) {
            throw AppException.badRequest("Assessment cycle is in status " + row.getStatus()
                    + " — only PENDING or REJECTED rows can be submitted.");
        }

        if (row.getDueDate() != null && LocalDate.now(ZoneIds.app()).isBefore(row.getDueDate())) {
            throw AppException.badRequest("This check is for " + row.getDueDate().format(DAY) + ". It can be filled in from that day on.");
        }
        if (req.getIsEffective() == null) throw AppException.badRequest("Say whether the CAPA is effective.");

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = (auth != null && auth.isAuthenticated()) ? auth.getName() : "SYSTEM";
        Long userId = orgSecurity.currentUser().map(u -> u.getId()).orElse(null);

        row.setActionObserved(req.getActionObserved());
        row.setEvidenceRef(req.getEvidenceRef());
        row.setIsEffective(req.getIsEffective());
        row.setStatus("SUBMITTED");
        row.setCompletedById(userId);
        row.setCompletedByName(username);
        row.setCompletedAt(LocalDateTime.now());
        row.setReviewStatus(null);   // clear any prior rejection
        row.setReviewComment(null);
        row.setReviewedById(null);
        row.setReviewedByName(null);
        row.setReviewedAt(null);

        QmsCapaAssessment saved = assessmentRepository.save(row);
        promoteCapaStatus(saved.getCapaId());
        return toResponse(saved);
    }

    /**
     * QA Reviewer accepts or rejects a submitted cycle.
     */
    @Audited(action = AuditAction.APPROVE, module = AuditModule.CAPA,
             entityType = "QmsCapaAssessment", entityIdArgIndex = 0,
             description = "QA Reviewer decided a CAPA effectiveness cycle")
    @Transactional
    public QmsCapaAssessmentResponse review(Long rowId, QmsCapaAssessmentReviewRequest req) {
        access.require(com.qms.common.enums.QmsRecordType.CAPA, com.qms.module.qms.common.access.QmsAction.QA_EFFECTIVENESS_REVIEW);
        QmsCapaAssessment row = requireRow(rowId);
        if (!"SUBMITTED".equalsIgnoreCase(row.getStatus())) {
            throw AppException.badRequest("Only SUBMITTED rows can be reviewed; this row is "
                    + row.getStatus());
        }

        String decision = req.getDecision();
        if (decision == null
                || (!decision.equalsIgnoreCase("ACCEPTED")
                 && !decision.equalsIgnoreCase("REJECTED"))) {
            throw AppException.badRequest("decision must be ACCEPTED or REJECTED");
        }
        if (req.getComment() == null || req.getComment().isBlank()) {
            throw AppException.badRequest("Review comment is required.");
        }

        // Phase 4 Stage 7H — EC questionnaire completeness gate.
        // A cycle cannot be ACCEPTED until every active EC question
        // (EC01..EC12 today) carries an answer. REJECTED paths skip
        // the gate so a reviewer can bounce a cycle for other reasons
        // without first answering every question. This closes the
        // regulator-relevant loop between the 12-point form and the
        // cycle's final verdict.
        if (decision.equalsIgnoreCase("ACCEPTED") && !ecService.isComplete(rowId)) {
            throw AppException.badRequest(
                "Cannot ACCEPT this cycle — the 12-point Effectiveness Check questionnaire " +
                "has unanswered questions. Complete every question (YES / NO / N_A) first, " +
                "or REJECT the cycle with a reason.");
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = (auth != null && auth.isAuthenticated()) ? auth.getName() : "SYSTEM";
        Long userId = orgSecurity.currentUser().map(u -> u.getId()).orElse(null);

        row.setReviewStatus(decision.toUpperCase());
        row.setReviewComment(req.getComment());
        row.setReviewedById(userId);
        row.setReviewedByName(username);
        row.setReviewedAt(LocalDateTime.now());
        row.setStatus(decision.equalsIgnoreCase("ACCEPTED") ? "ACCEPTED" : "REJECTED");

        QmsCapaAssessment saved = assessmentRepository.save(row);
        promoteCapaStatus(saved.getCapaId());
        return toResponse(saved);
    }

    // ── Helpers ──────────────────────────────────────────────

    /**
     * Re-evaluates the CAPA's overall status based on its assessment rows:
     *   • An accepted "not effective" → waits for a follow-up CAPA, then EFFECTIVENESS_FAILED + COMPLETE
     *   • Every row ACCEPTED  → EFFECTIVENESS_VERIFIED + COMPLETE
     *   • Any row SUBMITTED   → EFFECTIVENESS_REVIEW
     *   • Otherwise (some PENDING/REJECTED) → EFFECTIVENESS_PENDING
     */
    private void promoteCapaStatus(Long capaId) {
        Capa capa = requireCapa(capaId);

        long total       = assessmentRepository.countByCapaIdAndIsDeletedFalse(capaId);
        if (total == 0) return;
        long pending     = assessmentRepository.countByCapaIdAndStatusAndIsDeletedFalse(
                                capaId, "PENDING");
        long submitted   = assessmentRepository.countByCapaIdAndStatusAndIsDeletedFalse(
                                capaId, "SUBMITTED");
        long rejected    = assessmentRepository.countByCapaIdAndStatusAndIsDeletedFalse(
                                capaId, "REJECTED");
        // Not "review status <> ACCEPTED": that leaves out cycles without a review yet.
        long unaccepted  = total - assessmentRepository.countByCapaIdAndStatusAndIsDeletedFalse(
                                capaId, "ACCEPTED");

        QmsStatus newStatus;
        String summary;

        if (foundNotEffective(capaId)) {
            boolean handled = followUp(capaId) != null;
            newStatus = handled ? QmsStatus.EFFECTIVENESS_FAILED : QmsStatus.EFFECTIVENESS_REVIEW;
            summary   = handled ? "COMPLETE" : "IN_PROGRESS";
            if (handled) {   // the follow-up CAPA has its own checks
                for (QmsCapaAssessment row : assessmentRepository.findAllByCapaIdAndIsDeletedFalseOrderBySequenceNoAsc(capaId)) {
                    if (!"ACCEPTED".equalsIgnoreCase(row.getStatus())) row.setStatus("NOT_NEEDED");
                }
            }
        } else if (unaccepted == 0) {
            newStatus = QmsStatus.EFFECTIVENESS_VERIFIED;
            summary   = "COMPLETE";
        } else if (submitted > 0) {
            newStatus = QmsStatus.EFFECTIVENESS_REVIEW;
            summary   = "IN_PROGRESS";
        } else {
            // pending or rejected outstanding
            newStatus = QmsStatus.EFFECTIVENESS_PENDING;
            summary   = "IN_PROGRESS";
        }

        QmsStatus before = capa.getStatus();
        capa.setStatus(newStatus);
        capa.setAssessmentSummaryStatus(summary);
        capaRepository.save(capa);
        if (before != newStatus) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            events.publishEvent(com.qms.module.qms.common.notify.QmsTurn.moved(capa, before, auth == null ? null : auth.getName()));
        }

        log.debug("CAPA {} → {} (pending={}, submitted={}, rejected={}, unaccepted={})",
                capa.getRecordNumber(), newStatus, pending, submitted, rejected, unaccepted);
    }

    /** QA accepted a check that says the CAPA did not work. */
    public boolean foundNotEffective(Long capaId) {
        return assessmentRepository.findAllByCapaIdAndIsDeletedFalseOrderBySequenceNoAsc(capaId).stream()
                .anyMatch(r -> "ACCEPTED".equalsIgnoreCase(r.getStatus()) && Boolean.FALSE.equals(r.getIsEffective()));
    }

    /** The CAPA that QA raised to continue this one; a cancelled one does not count. */
    public Capa followUp(Long capaId) {
        return capaRepository.findById(capaId).map(Capa::getFollowUpCapaId).flatMap(capaRepository::findById)
                .filter(c -> !Boolean.TRUE.equals(c.getIsDeleted()) && c.getStatus() != QmsStatus.CANCELLED).orElse(null);
    }

    /** Called once a follow-up CAPA exists. */
    @Transactional
    public void followUpRaised(Long capaId) { promoteCapaStatus(capaId); }

    private static int monthsForFrequency(String f) {
        if (f == null) return 0;
        return switch (f.toUpperCase()) {
            case "MONTHLY"     -> 1;
            case "QUARTERLY"   -> 3;
            case "SEMI_ANNUAL" -> 6;
            case "ANNUAL"      -> 12;
            default            -> 0;
        };
    }

    private Capa requireCapa(Long id) {
        return capaRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("CAPA", id));
    }

    private QmsCapaAssessment requireRow(Long id) {
        return assessmentRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("CAPA Assessment row", id));
    }

    private QmsCapaAssessmentResponse toResponse(QmsCapaAssessment r) {
        return QmsCapaAssessmentResponse.builder()
                .id(r.getId())
                // P1 · Batch-2 — harmonised EC-###### display number.
                .recordNumber(r.getId() == null ? null : String.format("EC-%06d", r.getId()))
                .capaId(r.getCapaId())
                .sequenceNo(r.getSequenceNo())
                .dueDate(r.getDueDate())
                .status(r.getStatus())
                .actionObserved(r.getActionObserved())
                .evidenceRef(r.getEvidenceRef())
                .isEffective(r.getIsEffective())
                .completedById(r.getCompletedById())
                .completedByName(r.getCompletedByName())
                .completedAt(r.getCompletedAt())
                .reviewStatus(r.getReviewStatus())
                .reviewComment(r.getReviewComment())
                .reviewedById(r.getReviewedById())
                .reviewedByName(r.getReviewedByName())
                .reviewedAt(r.getReviewedAt())
                .build();
    }
}
