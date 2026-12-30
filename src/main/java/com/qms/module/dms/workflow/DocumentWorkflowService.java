package com.qms.module.dms.workflow;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.enums.ApprovalStep;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.repository.DocumentApprovalRepository;
import com.qms.module.dms.type.DocumentType;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Manages the document approval state machine.
 *
 * Allowed transitions:
 *   DRAFT       → UNDER_REVIEW  (submit)
 *   UNDER_REVIEW has one or two steps: a review first, for types that need it, then the approval
 *   UNDER_REVIEW → APPROVED     (approve — quorum met)
 *   UNDER_REVIEW → REJECTED     (reject)
 *   APPROVED    → EFFECTIVE     (publish; on the effective date if that is in the future)
 *   REJECTED    → (new DRAFT)   (corrected file uploaded as the next major version)
 *   EFFECTIVE   → OBSOLETE      (obsolete)
 *   EFFECTIVE   → SUPERSEDED    (system — when a newer version becomes effective)
 *   DRAFT, UNDER_REVIEW, APPROVED → WITHDRAWN (withdraw)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentWorkflowService {

    private final DocumentApprovalRepository approvalRepository;

    @Value("${dms.workflow.required-approvers:1}")
    private int requiredApprovers;

    // ── Submit ────────────────────────────────────────────────

    /**
     * @param type      says whether a review comes first, and the deadlines
     * @param reviewers everyone here must pass it on; empty means any one person with the review permission
     * @param approvers everyone here must approve; empty means any one person
     *                  with the approve permission (dms.workflow.required-approvers of them)
     */
    public void submit(Document doc, String comments, DocumentType type, List<User> reviewers, List<User> approvers) {
        assertStatus(doc, DocumentStatus.DRAFT, "submit");
        int needed = needed(type);
        boolean inOrder = Boolean.TRUE.equals(type.getInOrder());
        if (inOrder && approvers.isEmpty()) throw AppException.badRequest("Choose the approvers in the order in which they approve.");
        if (!approvers.isEmpty() && approvers.size() < needed) {
            throw AppException.badRequest("Choose at least " + needed + " approvers.");
        }
        if (reviewers.stream().anyMatch(r -> approvers.stream().anyMatch(x -> x.getId().equals(r.getId())))) {
            throw AppException.badRequest("Choose different people for the review and the approval.");
        }
        Authentication auth = currentAuth();
        doc.setStatus(DocumentStatus.UNDER_REVIEW);
        doc.setSubmittedAt(LocalDateTime.now());
        doc.setSubmittedByName(auth != null ? auth.getName() : "SYSTEM");
        doc.setSubmissionComment(comments);
        startStep(doc, Boolean.TRUE.equals(type.getReviewStep()) ? ApprovalStep.REVIEW : ApprovalStep.APPROVAL, type);
        doc.setApproversNeeded(needed);
        reviewers.forEach(u -> doc.getApprovals().add(pending(doc, u, ApprovalStep.REVIEW, inOrder ? reviewers.indexOf(u) + 1 : null)));
        approvers.forEach(u -> doc.getApprovals().add(pending(doc, u, ApprovalStep.APPROVAL, inOrder ? approvers.indexOf(u) + 1 : null)));
        log.info("Document {} v{} submitted for review", doc.getDocNumber(), doc.getVersion());
    }

    /** People who must approve a document of this type. */
    public int needed(DocumentType type) { return Math.max(requiredApprovers, type.getApproversNeeded() == null ? 1 : type.getApproversNeeded()); }

    /** The number that counted when the version was submitted. */
    private int needed(Document doc) { return doc.getApproversNeeded() == null ? requiredApprovers : doc.getApproversNeeded(); }

    private static void startStep(Document doc, ApprovalStep step, DocumentType type) {
        doc.setStep(step);
        doc.setStepDueOn(LocalDate.now(ZoneIds.app()).plusDays(step == ApprovalStep.REVIEW ? type.getReviewDays() : type.getApprovalDays()));
        doc.setStepToldOn(null);
    }

    /** Replaces the approvers who have not decided yet; one after another they go in the order given. Returns the ones newly asked. */
    public Set<Long> changeApprovers(Document doc, List<User> approvers) {
        assertStatus(doc, DocumentStatus.UNDER_REVIEW, "change approvers of");
        if (approvers.isEmpty()) throw AppException.badRequest("Choose at least one approver.");
        Set<Long> wanted = approvers.stream().map(User::getId).collect(Collectors.toSet());
        Set<Long> before = askedNow(doc).stream().map(DocumentApproval::getApproverId).collect(Collectors.toSet());
        boolean inOrder = doc.getApprovals().stream().anyMatch(a -> a.getStep() == doc.currentStep() && a.getSequenceNo() != null && a.getDecision() != DocumentStatus.WITHDRAWN);
        int done = (int) doc.getApprovals().stream().filter(a -> a.getStep() == doc.currentStep() && a.getDecision() == DocumentStatus.APPROVED).count();
        Set<Long> asked = new HashSet<>();
        for (DocumentApproval a : doc.getApprovals()) {
            if (a.getStep() != doc.currentStep()) continue;
            if (a.getDecision() == DocumentStatus.APPROVED) asked.add(a.getApproverId());
            if (a.getDecision() != DocumentStatus.UNDER_REVIEW) continue;
            if (wanted.contains(a.getApproverId())) asked.add(a.getApproverId());
            else noLongerNeeded(a);
        }
        List<User> added = approvers.stream().filter(u -> !asked.contains(u.getId())).toList();
        added.forEach(u -> doc.getApprovals().add(pending(doc, u, doc.currentStep(), null)));
        if (inOrder) {
            List<Long> order = approvers.stream().map(User::getId).toList();
            pendingOf(doc).forEach(a -> a.setSequenceNo(done + order.indexOf(a.getApproverId()) + 1));
        }
        if (pendingOf(doc).isEmpty()) throw AppException.badRequest("Choose someone who has not approved yet.");
        if (doc.currentStep() == ApprovalStep.APPROVAL && done + pendingOf(doc).size() < needed(doc)) {
            throw AppException.badRequest("This document needs " + needed(doc) + " approvals. Choose more people.");
        }
        return askedNow(doc).stream().map(DocumentApproval::getApproverId).filter(id -> !before.contains(id)).collect(Collectors.toSet());
    }

    private DocumentApproval pending(Document doc, User u, ApprovalStep step, Integer place) {
        return DocumentApproval.builder().document(doc).approverId(u.getId()).approverName(DmsPeople.nameOf(u))
                .step(step).sequenceNo(place).decision(DocumentStatus.UNDER_REVIEW).reviewCycle(currentReviewCycle(doc)).build();
    }

    /** Undecided rows of every step. */
    private static List<DocumentApproval> openRows(Document doc) {
        return doc.getApprovals().stream().filter(a -> a.getDecision() == DocumentStatus.UNDER_REVIEW).toList();
    }

    private static void noLongerNeeded(DocumentApproval a) {
        a.setDecision(DocumentStatus.WITHDRAWN);
        a.setDecidedAt(LocalDateTime.now());
    }

    /** People chosen for the current step who have not decided, in their order. Empty while anyone with the permission may approve. */
    public static List<DocumentApproval> pendingOf(Document doc) {
        return doc.getApprovals().stream().filter(a -> a.getDecision() == DocumentStatus.UNDER_REVIEW && a.getStep() == doc.currentStep())
                .sorted(Comparator.comparingInt(DocumentWorkflowService::place)).toList();
    }

    private static int place(DocumentApproval a) { return a.getSequenceNo() == null ? 0 : a.getSequenceNo(); }

    /** Those of them whose turn it is: everybody, or only the first one when they decide one after another. */
    public static List<DocumentApproval> askedNow(Document doc) {
        List<DocumentApproval> pending = pendingOf(doc);
        return pending.stream().filter(a -> place(a) == place(pending.get(0))).toList();
    }

    /** Whether a decision by one of these is wanted: chosen, or nobody was chosen. */
    public static boolean isAsked(Document doc, Set<Long> actingFor) {
        List<DocumentApproval> pending = askedNow(doc);
        return pending.isEmpty() || pending.stream().anyMatch(a -> actingFor.contains(a.getApproverId()));
    }

    /** Records the decision on the row that asked for it, or on a new one. */
    private void decide(Document doc, DocumentStatus decision, String comments, Set<Long> actingFor) {
        Authentication auth = currentAuth();
        Long me = extractUserId(auth);
        if (!isAsked(doc, actingFor)) {
            throw AppException.forbidden((pendingOf(doc).stream().anyMatch(a -> actingFor.contains(a.getApproverId())) ? "It is not your turn yet to " : "Other people were chosen to ") + (doc.currentStep() == ApprovalStep.REVIEW ? "review" : "approve") + " this version: "
                    + askedNow(doc).stream().map(DocumentApproval::getApproverName).collect(Collectors.joining(", ")) + ".");
        }
        DocumentApproval row = askedNow(doc).stream().filter(a -> actingFor.contains(a.getApproverId()))
                .min(Comparator.comparing(a -> !a.getApproverId().equals(me)))   // one's own row first
                .orElseGet(() -> {
                    DocumentApproval a = DocumentApproval.builder().document(doc).approverId(me)
                            .approverName(auth != null ? auth.getName() : "SYSTEM").step(doc.currentStep()).reviewCycle(currentReviewCycle(doc)).build();
                    doc.getApprovals().add(a);
                    return a;
                });
        row.setDecision(decision);
        if (!row.getApproverId().equals(me)) {
            row.setDecidedById(me);
            row.setDecidedByName(auth != null ? auth.getName() : "SYSTEM");
        }
        row.setComments(comments);
        row.setDecidedAt(LocalDateTime.now());
    }

    // ── Approve ───────────────────────────────────────────────

    /** Returns true when the review is done and the approval step starts. */
    public boolean approve(Document doc, String comments, DocumentType type, Set<Long> actingFor) {
        assertStatus(doc, DocumentStatus.UNDER_REVIEW, "approve");
        Authentication auth = currentAuth();

        // Record this approver's decision
        int cycle = currentReviewCycle(doc);
        if (isAuthor(doc, extractUserId(auth), auth != null ? auth.getName() : null)) {
            throw AppException.badRequest(
                    "You uploaded this version, so someone else must " + (doc.currentStep() == ApprovalStep.REVIEW ? "review" : "approve") + " it.");
        }
        if (hasApproved(doc, extractUserId(auth))) {
            throw AppException.badRequest("You already reviewed or approved this version. Someone else does the next step.");
        }
        decide(doc, DocumentStatus.APPROVED, comments, actingFor);

        if (doc.currentStep() == ApprovalStep.REVIEW) {
            if (!pendingOf(doc).isEmpty()) return false;
            startStep(doc, ApprovalStep.APPROVAL, type);
            return true;
        }

        // Check if quorum is met
        long approvedCount = doc.getApprovals().stream()
                .filter(a -> a.getReviewCycle() == cycle && a.getStep() == ApprovalStep.APPROVAL)
                .filter(a -> a.getDecision() == DocumentStatus.APPROVED)
                .count();

        if (pendingOf(doc).isEmpty() && approvedCount >= needed(doc)) {
            doc.setStatus(DocumentStatus.APPROVED);
            doc.setApprovedByName(auth != null ? auth.getName() : "SYSTEM");
            doc.setApprovedAt(LocalDateTime.now());
            doc.setApprovalComments(comments);
            log.info("Document {} v{} APPROVED ({}/{} approvers)",
                    doc.getDocNumber(), doc.getVersion(), approvedCount, needed(doc));
        } else {
            log.info("Document {} v{} — {}/{} approvers done, waiting for quorum",
                    doc.getDocNumber(), doc.getVersion(), approvedCount, needed(doc));
        }
        return false;
    }

    // ── Reject ────────────────────────────────────────────────

    public void reject(Document doc, String reason, Set<Long> actingFor) {
        assertStatus(doc, DocumentStatus.UNDER_REVIEW, "reject");
        if (reason == null || reason.isBlank()) {
            throw AppException.badRequest("Write what needs to change.");
        }
        decide(doc, DocumentStatus.REJECTED, reason, actingFor);
        openRows(doc).forEach(DocumentWorkflowService::noLongerNeeded);
        doc.setStatus(DocumentStatus.REJECTED);
        doc.setRejectionReason(reason);
        log.info("Document {} v{} REJECTED: {}", doc.getDocNumber(), doc.getVersion(), reason);
    }

    // ── Publish / make effective ──────────────────────────────

    /**
     * Makes the document effective, or schedules it when the date is in the
     * future: it then stays APPROVED (not visible in the library) with
     * publishedAt set, and EffectiveDateScheduler makes it effective on the day.
     * Without a date, the planned date from the upload counts if it is still
     * ahead, otherwise today.
     */
    public void publish(Document doc, LocalDate effectiveDate) {
        assertStatus(doc, DocumentStatus.APPROVED, "publish");
        LocalDate today = LocalDate.now(ZoneIds.app());
        LocalDate planned = doc.getEffectiveDate();
        LocalDate from = effectiveDate != null ? effectiveDate
                : planned != null && planned.isAfter(today) ? planned : today;
        if (doc.getExpiryDate() != null && !doc.getExpiryDate().isAfter(from)) {
            throw AppException.badRequest("This version expires on " + doc.getExpiryDate()
                    + ", which is not after its effective date. Choose an earlier date, or withdraw it and upload it with a later expiry date.");
        }
        doc.setEffectiveDate(from);
        doc.setPublishedAt(LocalDateTime.now());
        if (!from.isAfter(today)) doc.setStatus(DocumentStatus.EFFECTIVE);
        log.info("Document {} v{} {} from {}", doc.getDocNumber(), doc.getVersion(),
                doc.isEffective() ? "EFFECTIVE" : "scheduled to be effective", from);
    }

    /** The scheduled date has come. */
    public void activateScheduled(Document doc) {
        if (!doc.isScheduled()) {
            throw AppException.badRequest("Document " + doc.getDocNumber() + " is not scheduled.");
        }
        doc.setStatus(DocumentStatus.EFFECTIVE);
    }

    // ── Emergency release ────────────────────────────────────

    /** Effective at once; the approval follows by {@code checkBy}. */
    public void releaseInEmergency(Document doc, String reason, LocalDate checkBy) {
        if (doc.getStatus() != DocumentStatus.DRAFT && doc.getStatus() != DocumentStatus.UNDER_REVIEW) {
            throw AppException.badRequest("Only a draft or a document in review can be released in an emergency.");
        }
        openRows(doc).forEach(DocumentWorkflowService::noLongerNeeded);
        Authentication auth = currentAuth();
        doc.setEmergencyReason(reason);
        doc.setEmergencyById(extractUserId(auth));
        doc.setEmergencyByName(auth != null ? auth.getName() : "SYSTEM");
        doc.setEmergencyCheckBy(checkBy);
        doc.setStatus(DocumentStatus.EFFECTIVE);
        doc.setEffectiveDate(LocalDate.now(ZoneIds.app()));
        doc.setPublishedAt(LocalDateTime.now());
        log.warn("Document {} v{} released in an emergency: {}", doc.getDocNumber(), doc.getVersion(), reason);
    }

    /** The approval after an emergency release. Refused means: out of use, to be corrected. */
    public void checkEmergency(Document doc, boolean approved, String comments) {
        Authentication auth = currentAuth();
        String name = auth != null ? auth.getName() : "SYSTEM";
        doc.setEmergencyCheckedAt(LocalDateTime.now());
        doc.setEmergencyCheckedName(name);
        doc.getApprovals().add(DocumentApproval.builder().document(doc).approverId(extractUserId(auth)).approverName(name)
                .step(ApprovalStep.APPROVAL).decision(approved ? DocumentStatus.APPROVED : DocumentStatus.REJECTED)
                .comments(comments).decidedAt(LocalDateTime.now()).reviewCycle(currentReviewCycle(doc)).build());
        if (approved) {
            doc.setApprovedByName(name);
            doc.setApprovedAt(LocalDateTime.now());
            doc.setApprovalComments(comments);
        } else {
            doc.setStatus(DocumentStatus.REJECTED);
            doc.setRejectionReason(comments);
        }
    }

    // ── Obsolete ──────────────────────────────────────────────

    public void obsolete(Document doc, String reason) {
        if (doc.getStatus() != DocumentStatus.EFFECTIVE
                && doc.getStatus() != DocumentStatus.APPROVED) {
            throw AppException.badRequest(
                    "Only EFFECTIVE or APPROVED documents can be made obsolete. Current: "
                    + doc.getStatus());
        }
        doc.setStatus(DocumentStatus.OBSOLETE);
        doc.setClosedOn(LocalDate.now(ZoneIds.app()));
        doc.setObsoletedAt(LocalDateTime.now());
        doc.setClosingReason(reason);
        log.info("Document {} v{} OBSOLETE: {}", doc.getDocNumber(), doc.getVersion(), reason);
    }

    // ── Supersede (called when a newer version becomes effective) ─────────────

    public void supersede(Document doc) {
        if (doc.getStatus() == DocumentStatus.EFFECTIVE
                || doc.getStatus() == DocumentStatus.APPROVED) {
            doc.setStatus(DocumentStatus.SUPERSEDED);
            doc.setClosedOn(LocalDate.now(ZoneIds.app()));
            log.info("Document {} v{} SUPERSEDED", doc.getDocNumber(), doc.getVersion());
        }
    }

    // ── Withdraw (pulled before it becomes effective) ───────────────

    public void withdraw(Document doc, String reason) {
        if (doc.getStatus() != DocumentStatus.DRAFT
                && doc.getStatus() != DocumentStatus.UNDER_REVIEW
                && doc.getStatus() != DocumentStatus.APPROVED) {
            throw AppException.badRequest(
                    "Only DRAFT, UNDER_REVIEW or APPROVED documents can be withdrawn. Current: "
                    + doc.getStatus());
        }
        openRows(doc).forEach(DocumentWorkflowService::noLongerNeeded);
        doc.setStatus(DocumentStatus.WITHDRAWN);
        doc.setClosedOn(LocalDate.now(ZoneIds.app()));
        doc.setClosingReason(reason);
        log.info("Document {} v{} WITHDRAWN", doc.getDocNumber(), doc.getVersion());
    }

    // ── Who may approve ───────────────────────────────────────

    /** The person who uploaded a version may not approve it (segregation of duties). */
    public static boolean isAuthor(Document doc, Long userId, String username) {
        return doc.getAuthorId() != null
                ? doc.getAuthorId().equals(userId)
                : username != null && username.equalsIgnoreCase(doc.getAuthorName());
    }

    public static boolean hasApproved(Document doc, Long userId) {
        return userId != null && doc.getApprovals().stream()
                .anyMatch(a -> userId.equals(a.getDecidedById() != null ? a.getDecidedById() : a.getApproverId()) && a.getDecision() == DocumentStatus.APPROVED);
    }

    // ── Helpers ───────────────────────────────────────────────

    private void assertStatus(Document doc, DocumentStatus required, String operation) {
        if (doc.getStatus() != required) {
            throw AppException.badRequest(String.format(
                    "Cannot %s document in status %s. Required: %s",
                    operation, doc.getStatus(), required));
        }
    }

    private int currentReviewCycle(Document doc) {
        return doc.getApprovals().stream()
                .mapToInt(DocumentApproval::getReviewCycle)
                .max()
                .orElse(1);
    }

    private Authentication currentAuth() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    private Long extractUserId(Authentication auth) {
        if (auth == null) return null;
        try {
            Object principal = auth.getPrincipal();
            var method = principal.getClass().getMethod("getId");
            Object id = method.invoke(principal);
            return id instanceof Long l ? l : null;
        } catch (Exception ignored) { return null; }
    }
}
