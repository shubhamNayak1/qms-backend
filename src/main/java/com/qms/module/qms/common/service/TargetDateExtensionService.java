package com.qms.module.qms.common.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.dto.request.TargetDateExtensionDecision;
import com.qms.module.qms.common.dto.request.TargetDateExtensionRequest;
import com.qms.module.qms.common.dto.response.TargetDateExtensionResponse;
import com.qms.module.qms.common.dto.response.TcdExtensionHistoryResponse;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.entity.QmsTcdExtensionHistory;
import com.qms.module.qms.common.repository.QmsTcdExtensionHistoryRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Lightweight inline workflow for target-date extensions:
 *
 *   Initiator        → request()  : status = PENDING
 *   HOD / QA Reviewer → decide()   : status = APPROVED | REJECTED
 *
 * On APPROVED, the record's targetCompletionDate is bumped to the extension
 * date so reports / overdue checks reflect the new deadline.
 *
 * The decision and reason are appended to the record's comments column so
 * they appear on the printed Change Control Form ("Justification — Change
 * Control Exceeds Target Date").
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TargetDateExtensionService {

    private static final String STATUS_PENDING  = "PENDING";
    private static final String STATUS_APPROVED = "APPROVED";
    private static final String STATUS_REJECTED = "REJECTED";

    private static final Set<String> REASON_CODES = Set.of(
            "REGULATORY", "RESOURCE", "SCOPE_CHANGE",
            "INVESTIGATION_DEPTH", "DEPENDENCY", "OTHER"
    );

    /**
     * Phase 4 Stage 7G — hard cap on extension count. A 4th extension
     * reads to the regulator as an unmanaged programme, so block it.
     *
     * Stage 15A (Batch-4) — per-TRACKQS spec the cap is per record type:
     *   Deviation         → 3 extensions (1st HOD, 2nd Site Head, 3rd Site Head)
     *   CC / CAPA / rest  → 2 extensions (1st HOD, 2nd Site Head)
     * Investigation / Action Item / EC inherit the parent's cap since
     * they are modelled as child records; at this layer we see the parent
     * QmsRecordType directly and the cap drops to 2 by default.
     */
    private static final int MAX_LEVEL_DEFAULT   = 2;
    private static final int MAX_LEVEL_DEVIATION = 3;

    private int maxLevelFor(QmsRecordType recordType) {
        return recordType == QmsRecordType.DEVIATION
                ? MAX_LEVEL_DEVIATION
                : MAX_LEVEL_DEFAULT;
    }

    /** Tier name for the {@code approval_level}-indexed ladder.
     *
     *  Stage 15A (Batch-4) — the TRACKQS spec routes the 2nd extension
     *  (and the 3rd, Deviation-only) through <strong>Site Head</strong>
     *  rather than Head QA, so the ladder is HOD → SITE_HEAD → SITE_HEAD.
     *  Site Head alone can see the operational exposure of letting a
     *  record slip twice; QA Head's role at closure doesn't change. */
    private String tierForLevel(int level) {
        return switch (level) {
            case 1 -> "HOD";
            case 2 -> "SITE_HEAD";
            case 3 -> "SITE_HEAD";
            default -> "SITE_HEAD";
        };
    }

    /** True when the current user is in the tier required at this level. */
    private boolean actorMatchesTier(String tier, QmsRecord r) {
        if (orgSecurity.isSuperAdmin()) return true;
        return switch (tier == null ? "" : tier) {
            case "HOD"       -> orgSecurity.isCurrentUserHodOf(r.getDepartmentId())
                                || orgSecurity.isCurrentUserQaReviewer();
            case "QA_HEAD"   -> orgSecurity.isCurrentUserQaHead();
            case "SITE_HEAD" -> orgSecurity.isCurrentUserSiteHead();
            default          -> orgSecurity.isCurrentUserHodOf(r.getDepartmentId())
                                || orgSecurity.isCurrentUserQaReviewer()
                                || orgSecurity.isCurrentUserQaHead();
        };
    }

    private final QmsRecordLookupService           recordLookup;
    private final OrgSecurityService               orgSecurity;
    private final QmsTcdExtensionHistoryRepository historyRepo;

    public TargetDateExtensionResponse get(QmsRecordType recordType, Long recordId) {
        QmsRecord r = recordLookup.findByTypeAndId(recordType, recordId);
        return toResponse(r, null);
    }

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.QMS,
             entityType = "QmsRecord",
             description = "Target-date extension requested")
    @Transactional
    public TargetDateExtensionResponse request(QmsRecordType recordType, Long recordId,
                                                TargetDateExtensionRequest req) {
        QmsRecord r = recordLookup.findByTypeAndId(recordType, recordId);

        if (r.isTerminal()) {
            throw AppException.badRequest(
                    "Cannot request an extension on a record that is already " + r.getStatus() + ".");
        }
        if (STATUS_PENDING.equals(r.getTargetDateExtensionStatus())) {
            throw AppException.conflict(
                    "An extension request is already pending review.");
        }

        // Stage 15A (Batch-4) — per-record-type cap. CC/CAPA/Incident/MC
        // cap at 2 approved extensions; Deviation gets a 3rd per TRACKQS.
        // After the cap, the record stays Overdue and must be closed with
        // the delay documented.
        long priorApproved = historyRepo
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByRequestedAtDesc(recordType, recordId)
                .stream().filter(h -> STATUS_APPROVED.equals(h.getStatus())).count();
        int nextLevel = (int) priorApproved + 1;
        int maxLevel  = maxLevelFor(recordType);
        if (nextLevel > maxLevel) {
            throw AppException.badRequest(
                "Extension limit reached — " + recordType + " caps at " + maxLevel +
                " approved extension" + (maxLevel == 1 ? "" : "s") +
                ". No further extensions are allowed; close with delay and document the reason.");
        }
        String tier = tierForLevel(nextLevel);

        User actor = orgSecurity.currentUser().orElse(null);
        LocalDate previousTarget = r.getTargetCompletionDate();
        LocalDateTime now = LocalDateTime.now();

        r.setTargetDateExtensionDate(req.getExtensionDate());
        r.setTargetDateExtensionReason(req.getReason());
        r.setTargetDateExtensionStatus(STATUS_PENDING);
        r.setTargetDateExtensionRequestedById(actor != null ? actor.getId() : null);
        r.setTargetDateExtensionRequestedAt(now);
        // Clear previous decision metadata in case this is a re-request.
        r.setTargetDateExtensionDecidedById(null);
        r.setTargetDateExtensionDecidedAt(null);

        recordLookup.save(r);

        // Write the audit-grade history row. We don't bail if this fails —
        // the live state on qms_<module> is still correct — but we log.
        try {
            String code = normalizeReasonCode(req.getReasonCode());
            QmsTcdExtensionHistory h = QmsTcdExtensionHistory.builder()
                    .recordType(recordType)
                    .recordId(recordId)
                    .previousTargetDate(previousTarget)
                    .requestedDate(req.getExtensionDate())
                    .reasonCode(code)
                    .reasonText(req.getReason())
                    .status(STATUS_PENDING)
                    .requestedById(actor != null ? actor.getId() : -1L)
                    .requestedAt(now)
                    // Phase 4 Stage 7G — approval ladder metadata.
                    .approvalLevel(nextLevel)
                    .requiredApproverTier(tier)
                    .build();
            historyRepo.save(h);
        } catch (Exception e) {
            log.warn("Could not write tcd extension history row for {} #{}: {}",
                    recordType, recordId, e.getMessage());
        }

        log.info("Extension request: {} #{} → {}", recordType, recordId, req.getExtensionDate());
        return toResponse(r, null);
    }

    public List<TcdExtensionHistoryResponse> history(QmsRecordType recordType, Long recordId) {
        recordLookup.findByTypeAndId(recordType, recordId); // 404 if the record is gone
        return historyRepo.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByRequestedAtDesc(
                        recordType, recordId)
                .stream().map(TcdExtensionHistoryResponse::from).toList();
    }

    private String normalizeReasonCode(String raw) {
        if (raw == null) return "OTHER";
        String up = raw.trim().toUpperCase().replace('-', '_').replace(' ', '_');
        return REASON_CODES.contains(up) ? up : "OTHER";
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.QMS,
             entityType = "QmsRecord",
             description = "Target-date extension approve / reject decision recorded")
    @Transactional
    public TargetDateExtensionResponse decide(QmsRecordType recordType, Long recordId,
                                               TargetDateExtensionDecision dec) {
        QmsRecord r = recordLookup.findByTypeAndId(recordType, recordId);

        if (!STATUS_PENDING.equals(r.getTargetDateExtensionStatus())) {
            throw AppException.badRequest("No pending extension request to decide on.");
        }

        // Phase 4 Stage 7G — approval ladder.
        // The approver tier is set per level at request time. Fall back
        // to the open QA-reviewer-OR-HOD rule for legacy rows that
        // pre-date V91 (no approval_level stamped).
        var pending = historyRepo
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByRequestedAtDesc(recordType, recordId)
                .stream().filter(h -> STATUS_PENDING.equals(h.getStatus())).findFirst();
        String tier = pending.map(QmsTcdExtensionHistory::getRequiredApproverTier).orElse(null);
        boolean canDecide;
        if (tier != null && !tier.isBlank()) {
            canDecide = actorMatchesTier(tier, r);
        } else {
            // Legacy / un-ladder-stamped path.
            canDecide = orgSecurity.isSuperAdmin()
                    || orgSecurity.isCurrentUserHodOf(r.getDepartmentId())
                    || orgSecurity.isCurrentUserQaReviewer()
                    || orgSecurity.isCurrentUserQaHead();
        }
        if (!canDecide) {
            Integer level = pending.map(QmsTcdExtensionHistory::getApprovalLevel).orElse(null);
            throw AppException.forbidden(
                    "Extension level " + (level == null ? "?" : level) +
                    " needs a " + (tier == null ? "HOD/QA" : tier) + " decision.");
        }

        User actor = orgSecurity.currentUser().orElse(null);
        LocalDate extensionDate = r.getTargetDateExtensionDate();

        if (Boolean.TRUE.equals(dec.getApprove())) {
            r.setTargetDateExtensionStatus(STATUS_APPROVED);
            // Bump the record's effective target so overdue checks line up.
            r.setTargetCompletionDate(extensionDate);
        } else {
            r.setTargetDateExtensionStatus(STATUS_REJECTED);
        }
        r.setTargetDateExtensionDecidedById(actor != null ? actor.getId() : null);
        r.setTargetDateExtensionDecidedAt(LocalDateTime.now());

        // Append a human-readable trace into comments.
        String prev = r.getComments() == null ? "" : r.getComments() + "\n";
        r.setComments(prev + "[Target Date Extension "
                + r.getTargetDateExtensionStatus() + " — "
                + extensionDate + "] " + dec.getRemark());

        recordLookup.save(r);

        // Close out the matching PENDING history row for this record, if any.
        try {
            // Reuse the row we already fetched above when still PENDING.
            pending.ifPresent(h -> {
                h.setStatus(r.getTargetDateExtensionStatus());
                h.setDecidedById(actor != null ? actor.getId() : null);
                h.setDecidedAt(LocalDateTime.now());
                h.setDecisionRemark(dec.getRemark());
                historyRepo.save(h);
            });
        } catch (Exception e) {
            log.warn("Could not close tcd extension history row for {} #{}: {}",
                    recordType, recordId, e.getMessage());
        }

        log.info("Extension {} on {} #{}", r.getTargetDateExtensionStatus(), recordType, recordId);
        return toResponse(r, dec.getRemark());
    }

    // ─── Internals ──────────────────────────────────────────

    private TargetDateExtensionResponse toResponse(QmsRecord r, String decisionRemark) {
        return TargetDateExtensionResponse.builder()
                .recordId(r.getId())
                .previousTargetDate(r.getTargetCompletionDate())
                .extensionDate(r.getTargetDateExtensionDate())
                .reason(r.getTargetDateExtensionReason())
                .status(r.getTargetDateExtensionStatus())
                .requestedById(r.getTargetDateExtensionRequestedById())
                .requestedAt(r.getTargetDateExtensionRequestedAt())
                .decidedById(r.getTargetDateExtensionDecidedById())
                .decidedAt(r.getTargetDateExtensionDecidedAt())
                .decisionRemark(decisionRemark)
                .build();
    }
}
