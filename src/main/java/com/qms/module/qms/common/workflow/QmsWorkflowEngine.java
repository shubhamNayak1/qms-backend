package com.qms.module.qms.common.workflow;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.util.HtmlSanitizer;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.repository.QmsDepartmentAttachmentRepository;
import com.qms.module.qms.common.repository.QmsDepartmentCommentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Generic workflow engine — handles per-module status transitions.
 *
 * Each QmsRecord carries its recordType, which is used to look up the
 * correct transition graph in WorkflowTransition.
 *
 * Shorthand methods:
 *  submit()  — DRAFT → PENDING_HOD (start review)
 *  approve() — advance to canonical next step per module (skips optional branches)
 *  reject()  — current → REJECTED
 *  close()   — current → CLOSED (only if CLOSED is an allowed next status)
 *  cancel()  — current → CANCELLED
 *  reopen()  — CLOSED → DRAFT
 *
 * For optional branches (PENDING_SITE_HEAD, PENDING_CUSTOMER_COMMENT,
 * PENDING_ATTACHMENTS) use transition() with an explicit targetStatus.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QmsWorkflowEngine {

    private final ObjectMapper                      mapper;
    private final OrgSecurityService                orgSecurity;
    // UI-test round (2026-12-18): system-account block, self-approval block,
    // per-step e-signature and per-record status audit.
    private final com.qms.module.qms.common.service.QmsRecordGuard      recordGuard;
    private final com.qms.module.qms.common.service.EsignatureService   esignatureService;
    private final com.qms.module.audit.service.RecordChangeLogService   recordChangeLog;
    private final QmsDepartmentCommentRepository    deptCommentRepository;
    private final QmsDepartmentAttachmentRepository deptAttachmentRepository;
    // Batch C RED-5 — dept attachments now spawn per action-item.
    private final com.qms.module.qms.common.repository.QmsDepartmentActionItemRepository
            deptActionItemRepository;
    // Phase 4 Stage 2 — consults the Phase 3 #16 workflow-designer store
    // first, falls back to the hard-coded WorkflowTransition graph.
    private final WorkflowRuleResolver              workflowRules;
    // Phase 4 Stage 6B — fires RECORD_STATUS_CHANGED email after every
    // successful transition. Best-effort; never breaks the transition.
    private final com.qms.module.notification.service.QmsRecordNotifier notifier;
    // Phase 4 Stage 7B — formal CC# issuance at QA review.
    private final JdbcTemplate jdbcTemplate;

    private static final TypeReference<List<StatusHistoryEntry>> HISTORY_TYPE =
            new TypeReference<>() {};

    // ── Public API ────────────────────────────────────────────

    /**
     * Generic transition — validates per-module rules and applies the status change.
     * A non-blank comment is mandatory on every workflow action — this is enforced
     * in {@link #requireComment(String)} so callers receive a single, consistent
     * error and an audit trail entry is always meaningful.
     */
    public void transition(QmsRecord record, QmsStatus newStatus, String comment) {
        // Store remarks as clean HTML everywhere (history, signature, audit).
        comment = HtmlSanitizer.sanitize(comment);
        QmsStatus current = record.getStatus();
        // Round-N (2026-07-04) tester CC-Point-2 · Issue 4: the QA
        // Evaluation Phase-1 forward (PENDING_QA_REVIEW → PENDING_DEPT_COMMENT)
        // is a "route to depts for comment" step where the Remark /
        // Justification is intentionally optional. The frontend already
        // treats it as optional but the backend requireComment(...) check
        // was still 400ing every save with an empty comment. Skip the
        // hard requirement for this specific transition and fall back to
        // an audit-trail placeholder so the log row still says something
        // useful. All other transitions still require a comment.
        boolean remarkOptional = (current == QmsStatus.PENDING_QA_REVIEW
                                   && newStatus == QmsStatus.PENDING_DEPT_COMMENT);
        if (remarkOptional && (comment == null || comment.isBlank())) {
            comment = "(no additional remark — routed to departments for comment)";
        } else {
            requireComment(comment);
        }
        if (current == newStatus) {
            throw AppException.badRequest("Record is already in status " + current);
        }
        // Round-N (2026-07-04) tester CC-Point-2 · Issue 3: allow
        // "send back to any prior stage" — the actor at the current
        // stage can bounce the record to any status the record has
        // previously been in. This bypasses the forward-only graph
        // when the target appears in status_history but keeps the
        // position + comment gates intact. Returns to REJECTED /
        // CANCELLED / DEVIATION_SPAWNED terminal states are excluded.
        boolean isReturn = isReturnToPriorStage(record, newStatus)
                && !isTerminalStatus(newStatus);
        if (workflowRules.isSwitchedOff(record.getRecordType(), current, newStatus)) {
            throw AppException.badRequest("The current workflow does not allow moving this record from "
                    + current + " to " + newStatus + ".");
        }
        if (!isReturn
                && !workflowRules.isAllowed(record.getRecordType(), current, newStatus)) {
            throw AppException.badRequest(
                    workflowRules.transitionError(record.getRecordType(), current, newStatus));
        }
        // ── Positional authorisation ─────────────────────────────
        // Beyond the graph rules, the actor must hold the structural role
        // required for the target status (HOD of dept, QA Reviewer, etc.).
        // SUPER_ADMIN bypasses this gate. Source-aware override applies for
        // legitimate loop-backs (e.g. PENDING_DEPT_COMMENT → PENDING_QA_REVIEW
        // is owned by the HOD of the commenting dept, not by the HOD of
        // record's originating dept).
        // Round-N (2026-07-04) tester CC-Point-2 · Issue 3: for
        // "return to prior stage" the CURRENT stage's actor is the one
        // sending back, so the position rule is drawn from the source
        // (current) — same pattern as the existing Resend-to-DRAFT
        // override. We treat any prior-stage return like the DRAFT
        // resend for position purposes.
        // The bootstrap system administrator administers the platform; it
        // never acts on quality records (segregation of duties). Scheduled /
        // system transitions run without an authenticated user and pass.
        recordGuard.requireNotSystemAccount();

        if (isReturn) {
            requirePosition(record, current, QmsStatus.DRAFT);
        } else {
            requirePosition(record, current, newStatus);
            requireNotOwnRecord(record, current, newStatus);
            // Phase 4 Stage 2 — if an active designer definition supplies a
            // role_gate on this transition, enforce it alongside the position
            // gate. No-op when no store row exists or role_gate is empty.
            workflowRules.enforceStoreRoleGate(record.getRecordType(), current, newStatus);
        }

        // ── Cross-cutting state guards ───────────────────────────
        // Block forward-progression to RA Review (CC) / QA Investigation (MC)
        // until every QmsDepartmentComment requested for this record is
        // COMPLETED. Otherwise QA Reviewers can bypass the dept fan-out by
        // clicking Approve too early.
        requireDeptCommentsComplete(record, current, newStatus);

        // Market Complaint 45-day SLA: closure beyond 45 days from creation
        // is only allowed when an approved target-date extension is on
        // record. Forces the regulator-required extension flow.
        requireMcExtensionForLateClose(record, current, newStatus);

        // Deviation: every dept-attachment row must be APPROVED before the
        // record can move from PENDING_ATTACHMENTS to PENDING_VERIFICATION
        // (see flow chart's "All Department Attachment Should approved").
        requireDeptAttachmentsApproved(record, current, newStatus);

        // Deviation 30-day SLA — same pattern as the MC 45-day rule. Forces
        // an approved target-date extension when closure is late.
        requireExtensionForLateClose30(record, current, newStatus);

        // Every named workflow action (submit / approve / reject / close /
        // cancel) is e-signed. The signature is verified and stored here, in
        // the same transaction and only after every guard above has passed.
        StageRequiredFields.check(record, current, newStatus, isReturn);
        StageRequiredFields.checkExtra(record, workflowRules.extraRequiredFields(record.getRecordType(), current),
                newStatus, isReturn);

        QmsSignatureContext.Signature sig = QmsSignatureContext.consume();
        if (sig != null) {
            esignatureService.require(sig.password(), sig.meaning(),
                    record.getRecordType().name(), record.getId(), record.getRecordNumber(),
                    sig.action(), newStatus.name(), comment);
        }

        applyTransition(record, current, newStatus, comment);

        try {
            recordChangeLog.logStatus(record.getRecordType().name(), record.getId(),
                    record.getRecordNumber(), current.name(), newStatus.name(),
                    HtmlSanitizer.sanitize(comment), null);
        } catch (RuntimeException e) {
            log.error("Record audit (status) failed for {} {}: {}",
                    record.getRecordType(), record.getId(), e.getMessage());
        }

        // Phase 4 Stage 7B — CC formal number issuance. In the TRackQS
        // pharma convention the CC# is issued only when QA accepts
        // the record for review; until then record_number is just a
        // stable internal id for audit snapshots. We stamp the
        // regulator-visible CC# + issued_at on first entry to
        // PENDING_QA_REVIEW, and only once per record. The issued
        // sequence counts only rows that were themselves issued, so
        // DRAFTs that never reached QA don't eat a number.
        if (record.getRecordType() == com.qms.common.enums.QmsRecordType.CHANGE_CONTROL
                && newStatus == QmsStatus.PENDING_QA_REVIEW
                && record instanceof com.qms.module.qms.changecontrol.entity.ChangeControl cc
                && cc.getIssuedCcNumber() == null) {
            cc.setIssuedCcNumber(nextIssuedCcNumber());
            cc.setIssuedAt(LocalDateTime.now());
            log.info("CC {} formally issued as {} at QA review", cc.getRecordNumber(), cc.getIssuedCcNumber());
        }

        // ── Resend bookkeeping ──────────────────────────────────────
        // ANY reviewer state → DRAFT is a "Resend to Initiator" (Round-2
        // tester feedback widened this from HOD-only to every reviewer
        // stage). When that happens we:
        //   1. Increment resend_count so the timeline can render
        //      "this record was resent N times" downstream.
        //   2. Re-assign the record to the original raiser via
        //      assignedToId so the existing findActiveForUser query
        //      surfaces the DRAFT in their bell immediately.
        //   3. Stamp the resend comment into approval_comments so the
        //      Initiator opening the record sees the reviewer's reason
        //      without digging through status_history.
        if (newStatus == QmsStatus.DRAFT && current != QmsStatus.REJECTED
                && current != QmsStatus.REOPENED && current != QmsStatus.DRAFT) {
            Integer prior = record.getResendCount() != null ? record.getResendCount() : 0;
            record.setResendCount(prior + 1);
            if (record.getRaisedById() != null) {
                record.setAssignedToId(record.getRaisedById());
                record.setAssignedToName(record.getRaisedByName());
            }
            record.setApprovalComments(HtmlSanitizer.sanitize(comment));
        }

        // Set approval metadata when reaching certain statuses
        if (newStatus == QmsStatus.CLOSED || newStatus == QmsStatus.PENDING_HEAD_QA) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated()) {
                record.setApprovedByName(auth.getName());
                record.setApprovedAt(LocalDateTime.now());
            }
            if (newStatus == QmsStatus.CLOSED) {
                record.setClosedDate(LocalDate.now());
                record.setApprovalComments(HtmlSanitizer.sanitize(comment));
            }
        }

        // Round-3 R27: when Head QA approves and forwards (PENDING_HEAD_QA →
        // PENDING_VERIFICATION) auto-set the target completion date based on
        // the QA-assigned risk category, IF the field is still null.
        //   • Critical → +365 days
        //   • Major    → +90  days
        //   • Minor    → +30  days
        // We deliberately do nothing when the field is already set so a
        // human-supplied date isn't silently overwritten.
        // Round-3 R28: CC primary forward from PENDING_HEAD_QA now goes
        // through PENDING_ATTACHMENTS, so the auto-target-date applies on
        // that transition too.
        // Round-4 G3: Market Complaint closes directly from PENDING_HEAD_QA
        // without a verification step, so include CLOSED as a target — the
        // auto-target still helps the audit report show "due-vs-actual".
        if (current == QmsStatus.PENDING_HEAD_QA
                && (newStatus == QmsStatus.PENDING_VERIFICATION
                    || newStatus == QmsStatus.PENDING_ATTACHMENTS
                    || newStatus == QmsStatus.CLOSED)
                && record.getTargetCompletionDate() == null && record.getCategory() != null) {
            // Batch B RED-3 (2026-07-19): tester reference doc revises the day
            // counts. Minor was 30 → 90; Major was 90 → 180; Critical stays 365.
            int days = switch (record.getCategory().trim().toLowerCase()) {
                case "critical" -> 365;
                case "major"    -> 180;
                case "minor"    -> 90;
                default          -> 0;
            };
            if (days > 0) {
                record.setTargetCompletionDate(LocalDate.now().plusDays(days));
                log.info("Auto-set target_completion_date = {} ({} days, category={}) on record id={}",
                        record.getTargetCompletionDate(), days, record.getCategory(), record.getId());
            }
        }

        // Round-3 R28 + Round-4 G4: when CC / Deviation / Incident / CAPA
        // enter PENDING_ATTACHMENTS, auto-create a dept-attachment-request
        // row for each dept comment that flagged action_required = TRUE.
        // The respective dept HOD then uploads the supporting document +
        // remark, and Head QA approves each row before the record can
        // advance to PENDING_VERIFICATION (gated by the
        // requireDeptAttachmentsApproved guard above). Market Complaint
        // has no PENDING_ATTACHMENTS stage so it's excluded.
        boolean supportsAttachmentFanOut =
                record.getRecordType() == com.qms.common.enums.QmsRecordType.CHANGE_CONTROL
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.DEVIATION
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.INCIDENT
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.CAPA;
        if (supportsAttachmentFanOut
                && newStatus == QmsStatus.PENDING_ATTACHMENTS
                && current != QmsStatus.PENDING_ATTACHMENTS) {
            autoSpawnActionRequiredDeptAttachmentRows(record);
        }

        // Round-M (2026-06-27) tester CC-Point-1 · Issues 4 + 9: push a
        // human-readable description into the thread-local audit context
        // so the @Audited interceptor on the calling service method
        // writes something like
        //   "Change Control CC-202606-0021: DRAFT → PENDING_REVIEW ·
        //    Remark: Ready for review"
        // instead of the auto-generated boilerplate
        //   "SUBMIT on ChangeControl:51".
        // The interceptor prefers ctx.getDescription() over the annotation
        // default, so this takes over cleanly with no service-side changes.
        publishAuditDescription(record, current, newStatus, comment);

        // Phase 4 Stage 6B — fire the status-change email to the (new) assignee.
        // Best-effort: QmsRecordNotifier swallows its own exceptions so a mail
        // failure can never break the workflow transition that just succeeded.
        Authentication authForNotify = SecurityContextHolder.getContext().getAuthentication();
        String actor = (authForNotify != null && authForNotify.isAuthenticated())
                ? authForNotify.getName() : "SYSTEM";
        notifier.fireStatusChange(record, current, actor);
    }

    /**
     * Round-M audit description builder — see comment inside transition().
     * The resulting string is what a QA auditor sees on the Audit Trail
     * table's Description column, so keep it short, factual, and include
     * the record number, status transition, and the actor's remark.
     */
    private void publishAuditDescription(QmsRecord record,
                                          QmsStatus from,
                                          QmsStatus to,
                                          String comment) {
        String moduleLabel = humanModuleLabel(record.getRecordType());
        String recordRef   = record.getRecordNumber() != null
                ? record.getRecordNumber()
                : ("#" + record.getId());
        String remarkPart  = (comment != null && !comment.isBlank())
                ? " · Remark: " + truncate(comment.trim(), 200)
                : "";
        String desc = String.format("%s %s: %s → %s%s",
                moduleLabel, recordRef, from, to, remarkPart);

        // Truncate defensively — audit_logs.description is VARCHAR(500).
        AuditContextHolder.set(AuditContext.builder()
                .entityType(record.getRecordType().name())
                .entityId(record.getId())
                .description(truncate(desc, 480))
                .build());
    }

    private String humanModuleLabel(com.qms.common.enums.QmsRecordType type) {
        return switch (type) {
            case CHANGE_CONTROL   -> "Change Control";
            case CAPA             -> "CAPA";
            case DEVIATION        -> "Deviation";
            case INCIDENT         -> "Incident";
            case MARKET_COMPLAINT -> "Market Complaint";
            case AUDIT_SCHEDULE   -> "Audit Schedule";
            case OOS              -> "OOS";
        };
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private void autoSpawnActionRequiredDeptAttachmentRows(QmsRecord record) {
        // Batch C RED-5 (2026-07-19): spawn one placeholder attachment row
        // per action item rather than per action-required dept. Falls back
        // to the old per-dept behaviour when a dept flagged action_required
        // = TRUE but did not add any action items (backwards-compat with
        // records raised before V30).
        var actionRequiredComments = deptCommentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(
                        record.getRecordType(), record.getId())
                .stream()
                .filter(c -> Boolean.TRUE.equals(c.getActionRequired()))
                .toList();
        if (actionRequiredComments.isEmpty()) return;

        var existingRows = deptAttachmentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(
                        record.getRecordType(), record.getId());
        var existingActionItemIds = new java.util.HashSet<Long>();
        var existingOpenDeptIds   = new java.util.HashSet<Long>();
        for (var r : existingRows) {
            if (r.getActionItemId() != null) {
                existingActionItemIds.add(r.getActionItemId());
            }
            if (r.getActionItemId() == null
                    && !"APPROVED".equalsIgnoreCase(r.getStatus())) {
                existingOpenDeptIds.add(r.getDepartmentId());
            }
        }

        int created = 0;
        for (var c : actionRequiredComments) {
            if (c.getDepartmentId() == null) continue;
            var items = deptActionItemRepository
                    .findAllByDeptCommentIdAndIsDeletedFalseOrderByCreatedAtAsc(c.getId());
            if (items.isEmpty()) {
                // Fallback for pre-V30 records: one placeholder per dept.
                if (existingOpenDeptIds.contains(c.getDepartmentId())) continue;
                var row = com.qms.module.qms.common.entity.QmsDepartmentAttachment.builder()
                        .recordType(record.getRecordType())
                        .recordId(record.getId())
                        .departmentId(c.getDepartmentId())
                        .departmentName(c.getDepartmentName())
                        .status("PENDING")
                        .build();
                deptAttachmentRepository.save(row);
                created++;
                continue;
            }
            for (var it : items) {
                if (existingActionItemIds.contains(it.getId())) continue;
                var row = com.qms.module.qms.common.entity.QmsDepartmentAttachment.builder()
                        .recordType(record.getRecordType())
                        .recordId(record.getId())
                        .departmentId(c.getDepartmentId())
                        .departmentName(c.getDepartmentName())
                        .actionItemId(it.getId())
                        .status("PENDING")
                        .build();
                deptAttachmentRepository.save(row);
                created++;
            }
        }
        if (created > 0) {
            log.info("Auto-created {} dept-attachment-request row(s) on {} record id={}",
                    created, record.getRecordType(), record.getId());
        }
    }

    /**
     * Submit — DRAFT → PENDING_REVIEW.
     *
     * Round-L (2026-06-26): the submit shortcut now routes to the new
     * peer-review gate, not directly to HOD. The reviewer (another user
     * in the same department flagged is_dept_reviewer) is responsible
     * for forwarding the record to PENDING_HOD via approve() once they
     * have verified the captured fields.
     */
    public void submit(QmsRecord record, String comment) {
        // Follow an edited workflow whose first step is not peer review.
        QmsStatus target = record.getStatus() != QmsStatus.DRAFT ? QmsStatus.PENDING_REVIEW
                : workflowRules.primaryApprovalTarget(record.getRecordType(), QmsStatus.DRAFT)
                        .orElse(QmsStatus.PENDING_REVIEW);
        transition(record, target, comment);
    }

    /**
     * May the signed-in user make this move now, going by the workflow and the
     * role rules? The screens use it to hide buttons that would be refused.
     * Checks on the record's content (required fields, open comments) are left
     * to {@link #transition}, which explains them when they fail.
     */
    public boolean canMove(QmsRecord record, QmsStatus target) {
        QmsStatus from = record.getStatus();
        if (target == null || from == target) return false;
        boolean isReturn = isReturnToPriorStage(record, target) && !isTerminalStatus(target);
        try {
            recordGuard.requireNotSystemAccount();
            if (workflowRules.isSwitchedOff(record.getRecordType(), from, target)) return false;
            if (isReturn) {
                requirePosition(record, from, QmsStatus.DRAFT);
                return true;
            }
            if (!workflowRules.isAllowed(record.getRecordType(), from, target)) return false;
            requirePosition(record, from, target);
            requireNotOwnRecord(record, from, target);
            workflowRules.enforceStoreRoleGate(record.getRecordType(), from, target);
            return true;
        } catch (AppException refused) {
            return false;
        }
    }

    /**
     * A record's fields may be changed only by whoever is working on it now:
     * the raiser while it is a draft (or was rejected), afterwards the person
     * responsible for the current stage, or for sending it on from there.
     */
    public void requireCanEdit(QmsRecord record) {
        recordGuard.requireNotSystemAccount();
        QmsStatus at = record.getStatus();
        QmsRecordType type = record.getRecordType();
        if (at == QmsStatus.CLOSED || at == QmsStatus.CANCELLED || at == QmsStatus.DEVIATION_SPAWNED
                || at.name().startsWith("EFFECTIVENESS_")) {
            throw AppException.forbidden("This record is finished, so it can no longer be edited.");
        }
        java.util.Optional<QmsStatus> next = workflowRules.primaryApprovalTarget(type, at);

        if (at == QmsStatus.DRAFT || at == QmsStatus.REJECTED || at == QmsStatus.REOPENED) {
            Long me = orgSecurity.currentUser().map(u -> u.getId()).orElse(null);
            if (me != null && (me.equals(record.getRaisedById()) || me.equals(record.getAssignedToId()))) return;
            // Records from before the raiser was stored: their department head.
            if (record.getRaisedById() == null && orgSecurity.isCurrentUserHodOf(record.getDepartmentId())) return;
            // An edited workflow may hand the first step to a reviewer.
            if (at == QmsStatus.DRAFT && next.map(to -> canSendOn(record, to)).orElse(false)) return;
            throw AppException.forbidden("Only the person who raised this record can edit it at this stage.");
        }

        WorkflowPosition owner = WorkflowPosition.requiredFor(type, at, QmsStatus.REJECTED);
        if (owner != null && holds(owner, record)) return;
        // The verification form belongs to the originating department's HOD.
        if (at == QmsStatus.PENDING_VERIFICATION && type != QmsRecordType.CHANGE_CONTROL
                && holds(WorkflowPosition.HOD_OF_RECORD_DEPT, record)) return;
        // The form is saved together with the move, so whoever may send it on may save it.
        if (next.map(to -> canSendOn(record, to)).orElse(false)) return;
        if (workflowRules.isAllowed(type, at, QmsStatus.PENDING_SITE_HEAD)
                && canSendOn(record, QmsStatus.PENDING_SITE_HEAD)) return;
        throw AppException.forbidden("Only the person responsible for the current stage can edit this record.");
    }

    /** Who may make this move, going by the workflow that is live now. */
    private WorkflowPosition liveRule(QmsRecord record, QmsStatus from, QmsStatus to) {
        return WorkflowPosition.requiredFor(record.getRecordType(), from, to,
                workflowRules.primaryApprovalTarget(record.getRecordType(), from));
    }

    private boolean canSendOn(QmsRecord record, QmsStatus to) {
        WorkflowPosition p = liveRule(record, record.getStatus(), to);
        return p != null && p != WorkflowPosition.ANY_INITIATOR && holds(p, record);
    }

    /**
     * Approve — advances to the canonical next step for this module.
     * For optional branches, callers must use transition() with an explicit targetStatus.
     */
    public void approve(QmsRecord record, String comment) {
        QmsStatus target = workflowRules
                .primaryApprovalTarget(record.getRecordType(), record.getStatus())
                .orElseThrow(() -> AppException.badRequest(
                        "No primary approval path defined from " + record.getStatus() +
                        " for " + record.getRecordType() + ". Use /transition with an explicit targetStatus."));
        transition(record, target, comment);
    }

    /**
     * Reject — moves to REJECTED from any pending state.
     */
    public void reject(QmsRecord record, String comment) {
        if (!workflowRules.isAllowed(record.getRecordType(), record.getStatus(), QmsStatus.REJECTED)) {
            throw AppException.badRequest(
                    "Cannot reject a record in status " + record.getStatus());
        }
        transition(record, QmsStatus.REJECTED, comment);
        record.setApprovalComments(HtmlSanitizer.sanitize(comment));
    }

    /**
     * Close — moves to CLOSED (only when CLOSED is an allowed next status from current state).
     *
     * Round-2 I1: when closing FROM the Verification stage, every verification-
     * phase column the QA Reviewer is supposed to fill must be populated.
     * Without this guard a reviewer could click "Close Record" on an empty
     * verification form and end up with a closed record that's missing the
     * mandatory verification audit data.
     */
    public void close(QmsRecord record, String comment) {
        if (!workflowRules.isAllowed(record.getRecordType(), record.getStatus(), QmsStatus.CLOSED)) {
            throw AppException.badRequest(
                    "Cannot close a record in status " + record.getStatus() +
                    ". Allowed transitions: " + workflowRules.allowedFrom(record.getRecordType(), record.getStatus()));
        }
        requireVerificationFieldsFilled(record);
        transition(record, QmsStatus.CLOSED, comment);
    }

    private void requireVerificationFieldsFilled(QmsRecord record) {
        // Only enforce when closing from a verification stage. Other
        // closures (e.g. CAPA's PENDING_VERIFICATION_REVIEW → CLOSED) are
        // already gated by their stage's distinct guards.
        QmsStatus s = record.getStatus();
        if (s != QmsStatus.PENDING_VERIFICATION) return;

        List<String> missing = new ArrayList<>();
        if (isBlank(record.getVerificationActionTaken()))   missing.add("Action Taken");
        if (record.getVerificationEffectiveOn() == null)    missing.add("Effective On date");
        // Round-3 R29: Documents Reissue dropped from the verification form
        // and the close-side guard. The narrative captures it instead.
        if (!missing.isEmpty()) {
            throw AppException.badRequest(
                "Cannot close record — the following verification field(s) must be filled first: "
                + String.join(", ", missing) + ".");
        }
        // Round-3 R29: effective/implemented date cannot be in the past.
        if (record.getVerificationEffectiveOn().isBefore(LocalDate.now())) {
            throw AppException.badRequest(
                "Cannot close record — Effective / Implemented On date " +
                record.getVerificationEffectiveOn() + " is before today. Pick today or a future date.");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * Cancel — moves any non-terminal record to CANCELLED.
     */
    public void cancel(QmsRecord record, String comment) {
        if (record.isTerminal()) {
            throw AppException.badRequest(
                    "Cannot cancel a record that is already " + record.getStatus());
        }
        transition(record, QmsStatus.CANCELLED, comment);
    }

    /**
     * Reopen a closed record — CLOSED → DRAFT.
     */
    public void reopen(QmsRecord record, String comment) {
        if (record.getStatus() != QmsStatus.CLOSED) {
            throw AppException.badRequest("Only CLOSED records can be reopened");
        }
        transition(record, QmsStatus.DRAFT, comment);
        record.setClosedDate(null);
    }

    /**
     * Phase 4 Stage 6D — Un-submit (withdraw).
     *
     * Initiator pulls a record back to DRAFT from the first-reviewer stage
     * so they can keep editing before anyone else has worked on it.
     *
     * Allowed only when:
     *   • current status is PENDING_REVIEW or PENDING_HOD (no reviewer
     *     has acted yet);
     *   • the caller is the original raiser (or SUPER_ADMIN).
     *
     * Behaves like a normal transition — the comment-is-required rule
     * stands, the status-history row is written, the usual post-transition
     * notifier fires. Stage 6B workflow email + 6C in-app notification
     * therefore reach the (now re-assigned) raiser.
     */
    /**
     * Phase 4 Stage 7B — compute the next formal CC# at issuance.
     *
     * Format {@code CC-YYYYMM-NNNN}, same shape as record_number but
     * counting only already-issued CCs in the current month. A DRAFT
     * that was never promoted never eats a number.
     */
    private String nextIssuedCcNumber() {
        java.time.format.DateTimeFormatter fmt =
                java.time.format.DateTimeFormatter.ofPattern("yyyyMM");
        String ym = fmt.format(LocalDate.now());
        String prefix = "CC-" + ym + "-";
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM qms_change_control "
              + "WHERE issued_cc_number LIKE ?",
                Integer.class, prefix + "%");
        int next = (count == null ? 0 : count) + 1;
        return prefix + String.format("%04d", next);
    }

    public void unsubmit(QmsRecord record, String comment) {
        QmsStatus current = record.getStatus();
        if (current != QmsStatus.PENDING_REVIEW && current != QmsStatus.PENDING_HOD) {
            throw AppException.badRequest(
                    "Only records in PENDING_REVIEW or PENDING_HOD can be withdrawn (status = " + current + ")");
        }
        Long me = orgSecurity.currentUser().map(u -> u.getId()).orElse(null);
        if (me == null) throw AppException.forbidden("Not authenticated.");
        if (!orgSecurity.isSuperAdmin()
                && record.getRaisedById() != null
                && !record.getRaisedById().equals(me)) {
            throw AppException.forbidden("Only the original raiser can withdraw this record.");
        }
        transition(record, QmsStatus.DRAFT, comment);
        // transition() already handled the resend-to-initiator bookkeeping
        // because PENDING_REVIEW/PENDING_HOD → DRAFT walks the same path.
    }

    // ── Validation ─────────────────────────────────────────────

    /**
     * Every workflow action must carry a non-blank comment. This is a 21 CFR
     * Part 11 / GxP requirement — every status change must record an
     * intelligible reason alongside the actor and timestamp.
     */
    private void requireComment(String comment) {
        if (comment == null || comment.isBlank()) {
            throw AppException.badRequest(
                    "Comment is required for every workflow action.");
        }
    }

    /**
     * Enforces the structural role required to drive a record into the given
     * target status. SUPER_ADMIN bypasses every check. Statuses without a
     * mapped position (DRAFT, CANCELLED, REJECTED, REOPENED, optional
     * branches) are not gated here — the graph rules are enough.
     *
     * The source state ({@code from}) is consulted via
     * {@link WorkflowPosition#requiredFor(QmsStatus, QmsStatus)} so loop-back
     * transitions (e.g. PENDING_DEPT_COMMENT → PENDING_QA_REVIEW, owned by
     * the HOD of the commenting dept) work correctly.
     */
    private void requirePosition(QmsRecord record, QmsStatus from, QmsStatus target) {
        WorkflowPosition required = liveRule(record, from, target);
        if (required == null) return;
        // SUPER_ADMIN no longer bypasses positional checks: the system account
        // is blocked from QMS transitions entirely (see requireNotSystemAccount).

        boolean ok = holds(required, record);

        if (!ok && WorkflowPosition.isReopen(from, target)) {
            throw AppException.forbidden("Only Head QA can reopen this record.");
        }
        if (!ok && target == QmsStatus.REJECTED) {
            throw AppException.forbidden(
                    "Only the person responsible for the current stage can reject this record. Required: " + required);
        }
        if (!ok) {
            throw AppException.forbidden(
                    "Your role does not permit moving this record to " + target +
                    ". Required: " + required);
        }
    }

    /** Does the signed-in user hold this position for this record? */
    private boolean holds(WorkflowPosition required, QmsRecord record) {
        return switch (required) {
            case ANY_INITIATOR          -> orgSecurity.currentUser().isPresent();
            case DEPT_REVIEWER_OF_RECORD_DEPT ->
                orgSecurity.isCurrentUserDeptReviewerOf(record.getDepartmentId());
            case HOD_OF_RECORD_DEPT     -> orgSecurity.isCurrentUserHodOf(record.getDepartmentId());
            case HOD_OF_COMMENTING_DEPT ->
                // Three accepted actors for source-aware loop-backs out of
                // PENDING_DEPT_COMMENT:
                //   1. The explicitly flagged commenting dept's HOD.
                //   2. The HOD of any dept that has a PENDING comment row
                //      on this record (CC / MC fan-out: multiple depts
                //      pending simultaneously, no single "current" dept).
                //   3. The QA Reviewer / Head — they own the canonical
                //      "advance after all comments are in" transition,
                //      which the completion guard below enforces.
                orgSecurity.isCurrentUserHodOf(record.getCommentingDepartmentId())
                || isCurrentUserHodOfAnyPendingComment(record)
                || orgSecurity.isCurrentUserQaReviewer()
                || orgSecurity.isCurrentUserQaHead();
            case QA_REVIEWER            -> orgSecurity.isCurrentUserQaReviewer()
                                            || orgSecurity.isCurrentUserQaHead();
            case QA_HEAD                -> orgSecurity.isCurrentUserQaHead();
            case RA                     -> orgSecurity.isCurrentUserRa();
            case SITE_HEAD              -> orgSecurity.isCurrentUserSiteHead();
        };
    }

    /**
     * Independent review: the user who raised a record can't perform its
     * review or approval steps (peer review, QA review, Head QA, Site Head,
     * RA). HOD steps stay open to an HOD who raised a record in their own
     * department, since there is only one HOD per department.
     */
    private void requireNotOwnRecord(QmsRecord record, QmsStatus from, QmsStatus target) {
        WorkflowPosition required = liveRule(record, from, target);
        if (required == null) return;
        boolean independent = switch (required) {
            case DEPT_REVIEWER_OF_RECORD_DEPT, QA_REVIEWER, QA_HEAD, SITE_HEAD, RA -> true;
            default -> false;
        };
        if (!independent || record.getRaisedById() == null) return;
        Long me = orgSecurity.currentUser().map(u -> u.getId()).orElse(null);
        if (record.getRaisedById().equals(me)) {
            throw AppException.forbidden(
                    "You raised this record, so a different user must complete this review or approval step.");
        }
    }

    private boolean isCurrentUserHodOfAnyPendingComment(QmsRecord record) {
        var pendingRows = deptCommentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(
                        record.getRecordType(), record.getId())
                .stream()
                .filter(r -> "PENDING".equalsIgnoreCase(r.getStatus()))
                .toList();
        for (var row : pendingRows) {
            if (orgSecurity.isCurrentUserHodOf(row.getDepartmentId())) return true;
        }
        return false;
    }

    /**
     * Block forward-progression out of PENDING_DEPT_COMMENT until every
     * requested department comment has been filled. Without this guard,
     * the QA Reviewer could bypass the cross-functional review entirely
     * by clicking "Approve" the moment they invited the depts.
     *
     * Applies to:
     *   • CHANGE_CONTROL   : PENDING_DEPT_COMMENT → PENDING_RA_REVIEW
     *   • MARKET_COMPLAINT : PENDING_DEPT_COMMENT → PENDING_INVESTIGATION
     *
     * The send-back transitions (e.g. PENDING_DEPT_COMMENT → PENDING_QA_REVIEW
     * for CC / Deviation / Incident) are intentionally NOT gated — a dept
     * HOD spotting a problem must be able to bounce the record without
     * waiting on its peers. For Deviation and Incident the loop-back IS
     * the canonical advance (back to QA Review), so we leave it ungated;
     * QA's onward forward to RA / Site Head / Head QA is gated separately
     * because it doesn't usually need every dept comment to be filled —
     * QA can re-invite a missed dept later if needed.
     */
    private void requireDeptCommentsComplete(QmsRecord record, QmsStatus from, QmsStatus to) {
        if (from != QmsStatus.PENDING_DEPT_COMMENT) return;

        // Any move that carries the record on, so an edited workflow that goes
        // to another stage from here cannot skip the open comments.
        boolean isForward = switch (to) {
            case DRAFT, PENDING_REVIEW, PENDING_HOD, PENDING_QA_REVIEW, REJECTED, CANCELLED -> false;
            default -> true;
        };
        if (!isForward) return;

        long pendingCount = deptCommentRepository
                .countByRecordTypeAndRecordIdAndStatusAndIsDeletedFalse(
                        record.getRecordType(), record.getId(), "PENDING");
        if (pendingCount > 0) {
            String forwardLabel = switch (to) {
                case PENDING_RA_REVIEW     -> "RA Evaluation";
                case PENDING_INVESTIGATION -> "QA Investigation";
                default                    -> "the next stage";
            };
            throw AppException.badRequest(
                    "Cannot forward to " + forwardLabel + " while " + pendingCount +
                    " department comment(s) are still pending. " +
                    "Each requested department's HOD must complete their comment first.");
        }
    }

    /**
     * Dept-attachment-approval gate — per "All the department Attachment
     * should be Approved" callout on both the Deviation and Incident flow
     * charts. The record cannot advance from PENDING_ATTACHMENTS to
     * PENDING_VERIFICATION until every QmsDepartmentAttachment row on the
     * record has reached APPROVED.
     *
     * Pending or REJECTED rows both block progression — the latter forces
     * Head QA to either flip the row to APPROVED with a note, or send the
     * dept's row back for a re-upload before closure can run.
     */
    private void requireDeptAttachmentsApproved(QmsRecord record, QmsStatus from, QmsStatus to) {
        // Round-3 R28: CHANGE_CONTROL joins Deviation / Incident / CAPA in
        // routing through PENDING_ATTACHMENTS so dept-uploaded supporting
        // documents are gated before Verification.
        boolean applies =
                record.getRecordType() == com.qms.common.enums.QmsRecordType.DEVIATION
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.INCIDENT
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.CAPA
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.CHANGE_CONTROL;
        if (!applies) return;
        if (from != QmsStatus.PENDING_ATTACHMENTS) return;
        boolean isForward = switch (to) {
            case PENDING_VERIFICATION -> true;
            case DRAFT, REJECTED, CANCELLED -> false;
            // Another stage: only an edited workflow sends the record on to one from here.
            default -> !isReturnToPriorStage(record, to);
        };
        if (!isForward) return;

        long unapproved = deptAttachmentRepository
                .countByRecordTypeAndRecordIdAndStatusNotAndIsDeletedFalse(
                        record.getRecordType(), record.getId(), "APPROVED");
        if (unapproved > 0) {
            String nextLabel;
            if (to != QmsStatus.PENDING_VERIFICATION) nextLabel = "the next stage";
            else switch (record.getRecordType()) {
                case DEVIATION -> nextLabel = "Investigation Summary";
                case CAPA      -> nextLabel = "Verification/Add";
                default        -> nextLabel = "Verification";
            }
            throw AppException.badRequest(
                    "Cannot move to " + nextLabel + " while " + unapproved +
                    " department attachment(s) are not yet APPROVED. " +
                    "Head QA must approve every department's attachment first.");
        }
    }

    /**
     * 30-day SLA on closure for Deviation and Incident. Mirrors the MC
     * 45-day rule but at 30 days. If closure is attempted past day 30,
     * the engine requires an APPROVED target-date extension.
     */
    private void requireExtensionForLateClose30(QmsRecord record, QmsStatus from, QmsStatus to) {
        boolean applies =
                record.getRecordType() == com.qms.common.enums.QmsRecordType.DEVIATION
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.INCIDENT
             || record.getRecordType() == com.qms.common.enums.QmsRecordType.CAPA;
        if (!applies) return;
        if (to != QmsStatus.CLOSED) return;
        if (record.getCreatedAt() == null) return;

        long daysSinceCreation = ChronoUnit.DAYS.between(
                record.getCreatedAt().toLocalDate(), LocalDate.now());
        if (daysSinceCreation <= 30) return;

        String extStatus = record.getTargetDateExtensionStatus();
        if (!"APPROVED".equalsIgnoreCase(extStatus)) {
            String typeLabel = record.getRecordType().name().replace("_", " ");
            throw AppException.badRequest(
                    "This " + typeLabel + " is " + daysSinceCreation +
                    " days old and cannot be closed without an approved target-date extension. " +
                    "Request an extension from the Target Date Extension panel and have Head QA approve it first.");
        }
    }

    /**
     * Market Complaint 45-day SLA. Per the spec, every MC must reach CLOSED
     * within 45 days of creation. If not, the closure path is blocked until
     * a target-date extension is requested AND approved.
     *
     * The extension lifecycle is already modelled inline on QmsRecord via
     * {@code targetDateExtensionStatus} (PENDING / APPROVED / REJECTED). Here
     * we only enforce the close-side gate; requesting / deciding extensions
     * lives in TargetDateExtensionService.
     */
    private void requireMcExtensionForLateClose(QmsRecord record,
                                                 QmsStatus from,
                                                 QmsStatus to) {
        if (record.getRecordType() != com.qms.common.enums.QmsRecordType.MARKET_COMPLAINT) return;
        if (to != QmsStatus.CLOSED) return;
        if (record.getCreatedAt() == null) return;

        long daysSinceCreation = ChronoUnit.DAYS.between(
                record.getCreatedAt().toLocalDate(), LocalDate.now());
        if (daysSinceCreation <= 45) return;

        String extStatus = record.getTargetDateExtensionStatus();
        if (!"APPROVED".equalsIgnoreCase(extStatus)) {
            throw AppException.badRequest(
                    "This Market Complaint is " + daysSinceCreation +
                    " days old and cannot be closed without an approved target-date extension. " +
                    "Request an extension from the Target Date Extension panel and have Head QA approve it first.");
        }
    }

    /**
     * Returns the deserialized status history for a record.
     */
    public List<StatusHistoryEntry> getHistory(QmsRecord record) {
        return deserializeHistory(record.getStatusHistory());
    }

    // Round-N (2026-07-04) tester CC-Point-2 · Issue 3 — helpers for
    // "send back to any prior stage".

    /**
     * True when the target status appears in the record's status
     * history — i.e. the record has been in that state before, so a
     * bounce-back to it is a legitimate "return" transition rather
     * than an arbitrary forward jump.
     */
    private boolean isReturnToPriorStage(QmsRecord record, QmsStatus target) {
        if (target == null) return false;
        // Going on to the next step is never a return, even when the record was
        // there before and got sent back: every forward check applies again.
        if (workflowRules.primaryApprovalTarget(record.getRecordType(), record.getStatus())
                .filter(next -> next == target).isPresent()) return false;
        var history = deserializeHistory(record.getStatusHistory());
        for (var entry : history) {
            if (entry.getFromStatus() == target || entry.getToStatus() == target) {
                return true;
            }
        }
        return false;
    }

    private boolean isTerminalStatus(QmsStatus s) {
        return s == QmsStatus.CLOSED || s == QmsStatus.REJECTED
            || s == QmsStatus.CANCELLED || s == QmsStatus.DEVIATION_SPAWNED
            || s == QmsStatus.EFFECTIVENESS_VERIFIED;
    }

    /**
     * Phase 4 Stage 8H — write a REASSIGN marker to status history.
     * Status is unchanged; fromStatus == toStatus == current status,
     * comment carries the "oldOwner → newOwner" trail plus the admin
     * reason so the history UI shows the swap alongside other events.
     */
    public void appendReassignHistory(QmsRecord record,
                                      String previousOwner,
                                      String newOwner,
                                      String reason) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = (auth != null && auth.isAuthenticated()) ? auth.getName() : "SYSTEM";

        String label = "[REASSIGN] " + previousOwner + " → " + newOwner
                + (reason != null ? " — " + reason : "");
        List<StatusHistoryEntry> history = deserializeHistory(record.getStatusHistory());
        history.add(StatusHistoryEntry.of(record.getStatus(), record.getStatus(),
                username, null, label));
        record.setStatusHistory(serializeHistory(history));

        log.info("QMS reassign: {} {} {} → {} by {} (reason: {})",
                record.getRecordType(), record.getRecordNumber(),
                previousOwner, newOwner, username, reason);
    }

    // ── Internals ─────────────────────────────────────────────

    private void applyTransition(QmsRecord record, QmsStatus from,
                                  QmsStatus to, String comment) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = (auth != null && auth.isAuthenticated()) ? auth.getName() : "SYSTEM";

        List<StatusHistoryEntry> history = deserializeHistory(record.getStatusHistory());
        history.add(StatusHistoryEntry.of(from, to, username, null, comment));
        record.setStatusHistory(serializeHistory(history));
        record.setStatus(to);

        log.debug("QMS workflow: {} record {} transitioned {} → {} by {}",
                record.getRecordType(), record.getRecordNumber(), from, to, username);
    }

    private List<StatusHistoryEntry> deserializeHistory(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            return mapper.readValue(json, HISTORY_TYPE);
        } catch (JsonProcessingException e) {
            log.warn("Could not parse status history JSON: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    private String serializeHistory(List<StatusHistoryEntry> history) {
        try {
            return mapper.writeValueAsString(history);
        } catch (JsonProcessingException e) {
            log.error("Could not serialize status history: {}", e.getMessage());
            return "[]";
        }
    }
}
