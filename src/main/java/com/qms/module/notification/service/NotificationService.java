package com.qms.module.notification.service;

import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.repository.DocumentApprovalRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.lms.entity.AssessmentAttempt;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingCertificate;
import com.qms.module.lms.repository.AssessmentAttemptRepository;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingCertificateRepository;
import com.qms.module.notification.dto.NotificationCategory;
import com.qms.module.notification.dto.NotificationItem;
import com.qms.module.notification.dto.NotificationSeverity;
import com.qms.module.notification.dto.NotificationSummary;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.changecontrol.repository.ChangeControlRepository;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.complaint.repository.MarketComplaintRepository;
import com.qms.module.qms.common.repository.QmsDepartmentAttachmentRepository;
import com.qms.module.qms.common.repository.QmsDepartmentCommentRepository;
import com.qms.module.qms.deviation.repository.DeviationRepository;
import com.qms.module.qms.incident.repository.IncidentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.module.user.service.PasswordPolicyService;
import com.qms.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationService {

    // ── Repositories ──────────────────────────────────────────

    private final UserRepository                  userRepository;
    private final PasswordPolicyService           passwordPolicyService;
    private final OrgSecurityService              orgSecurityService;
    private final QmsDepartmentCommentRepository  deptCommentRepository;
    private final QmsDepartmentAttachmentRepository deptAttachmentRepository;

    // QMS
    private final CapaRepository               capaRepository;
    private final DeviationRepository          deviationRepository;
    private final IncidentRepository           incidentRepository;
    private final ChangeControlRepository      changeControlRepository;
    private final MarketComplaintRepository    marketComplaintRepository;

    // DMS
    private final DocumentRepository           documentRepository;
    private final DocumentApprovalRepository   documentApprovalRepository;

    // LMS
    private final EnrollmentRepository         enrollmentRepository;
    private final TrainingCertificateRepository certificateRepository;
    private final AssessmentAttemptRepository  attemptRepository;

    // ── Thresholds ────────────────────────────────────────────

    private static final int DUE_SOON_DAYS           = 7;   // QMS / LMS due-soon window
    private static final int CERT_EXPIRY_WARN_DAYS   = 30;  // cert expiry warning
    private static final int DOC_EXPIRY_WARN_DAYS    = 30;  // document expiry warning
    private static final int DOC_REVIEW_WARN_DAYS    = 30;  // document review-due warning
    private static final int PWD_EXPIRY_WARN_DAYS    = 7;   // password expiry warning
    private static final int TERMINAL_NOTIFY_DAYS    = 30;  // notify participants of terminal status for 30 days

    /** Statuses that require a manager / QA-officer to act (approval queue). */
    private static final List<QmsStatus> MANAGER_APPROVAL_STATUSES = List.of(
            QmsStatus.PENDING_HEAD_QA,
            QmsStatus.PENDING_HOD,
            QmsStatus.PENDING_SITE_HEAD
    );

    private static final List<QmsStatus> QA_REVIEW_STATUSES = List.of(
            QmsStatus.PENDING_QA_REVIEW,
            QmsStatus.PENDING_DEPT_COMMENT,
            QmsStatus.PENDING_RA_REVIEW
    );

    // ─────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────

    public NotificationSummary getNotificationsForCurrentUser() {
        Long userId = SecurityUtils.getCurrentUserId()
                .orElseThrow(() -> AppException.unauthorized("Not authenticated"));

        User user = userRepository.findByIdAndIsDeletedFalse(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));

        Set<String> roles = user.getRoles().stream()
                .map(Role::getName)
                .collect(Collectors.toSet());

        // Positional checks (post-V18) — driven by org structure, not flat roles.
        // Falls back to legacy flat-role names so users created before V18 still
        // see their full notification view.
        boolean isManager = roles.contains("SUPER_ADMIN")
                || roles.contains("QA_MANAGER")            // legacy
                || orgSecurityService.isUserQaHead(user)
                || orgSecurityService.isUserSiteHead(user);

        boolean isQaOfficer = roles.contains("QA_OFFICER") // legacy
                || orgSecurityService.isUserQaReviewer(user);

        boolean isAuditor = roles.contains("AUDITOR")      // legacy
                || orgSecurityService.isUserRa(user);

        // The blanket approval queues in buildQmsNotifications predate the org
        // structure. They are now only for legacy flat-role users with no org
        // position: everyone else (super admin, QA head, site head, HODs, QA
        // reviewers) is routed precisely by buildPositionalQmsNotifications,
        // so the bell lists only records that are really waiting on them —
        // the same rule as the dashboard's "On you".
        boolean legacyManagerQueue = roles.contains("QA_MANAGER")
                && !orgSecurityService.isUserQaHead(user) && !orgSecurityService.isUserSiteHead(user);
        boolean legacyQaQueue = roles.contains("QA_OFFICER") && !orgSecurityService.isUserQaReviewer(user);

        LocalDate today = LocalDate.now();

        List<NotificationItem> all = new ArrayList<>();
        all.addAll(buildSystemNotifications(user, today));
        all.addAll(buildQmsNotifications(userId, legacyManagerQueue, legacyQaQueue, today));
        all.addAll(buildPositionalQmsNotifications(user, today, all));
        all.addAll(buildDmsNotifications(userId, isManager || isQaOfficer || isAuditor, today));
        all.addAll(buildLmsNotifications(userId, isManager, today));

        // Sort: CRITICAL → WARNING → INFO, then earliest dueDate first (null last)
        all.sort(Comparator
                .comparingInt((NotificationItem n) -> n.getSeverity().ordinal())
                .thenComparing(n -> n.getDueDate() != null ? n.getDueDate() : LocalDate.MAX));

        // Aggregate counts
        Map<String, Integer> countByCategory = all.stream()
                .collect(Collectors.groupingBy(
                        n -> n.getCategory().name(),
                        Collectors.summingInt(n -> 1)));

        long critical = all.stream().filter(n -> n.getSeverity() == NotificationSeverity.CRITICAL).count();
        long warning  = all.stream().filter(n -> n.getSeverity() == NotificationSeverity.WARNING).count();
        long info     = all.stream().filter(n -> n.getSeverity() == NotificationSeverity.INFO).count();

        return NotificationSummary.builder()
                .totalCount(all.size())
                .criticalCount((int) critical)
                .warningCount((int) warning)
                .infoCount((int) info)
                .countByCategory(countByCategory)
                .notifications(all)
                .build();
    }

    // ─────────────────────────────────────────────────────────
    // SYSTEM notifications
    // ─────────────────────────────────────────────────────────

    private List<NotificationItem> buildSystemNotifications(User user, LocalDate today) {
        List<NotificationItem> items = new ArrayList<>();

        // 1 — Must change password (forced by admin or first login)
        if (Boolean.TRUE.equals(user.getMustChangePassword())) {
            items.add(NotificationItem.builder()
                    .title("Password Change Required")
                    .message("Your password must be changed before you can continue using the system.")
                    .severity(NotificationSeverity.CRITICAL)
                    .category(NotificationCategory.SYSTEM)
                    .module("PASSWORD")
                    .actionRequired("Change your password immediately")
                    .link("/profile/change-password")
                    .createdAt(LocalDateTime.now())
                    .build());
        }

        // 2 — Password expiring soon (based on active policy)
        int validPeriod = passwordPolicyService.getActiveValidPeriod();
        if (validPeriod > 0 && user.getPasswordChangedAt() != null) {
            LocalDate expiryDate = user.getPasswordChangedAt().toLocalDate().plusDays(validPeriod);
            long daysLeft = today.until(expiryDate, ChronoUnit.DAYS);

            if (daysLeft >= 0 && daysLeft <= PWD_EXPIRY_WARN_DAYS) {
                items.add(NotificationItem.builder()
                        .title("Password Expiring Soon")
                        .message("Your password will expire in " + daysLeft + " day(s) on " + expiryDate + ". "
                                + "Please change it before it expires to avoid being locked out.")
                        .severity(NotificationSeverity.WARNING)
                        .category(NotificationCategory.SYSTEM)
                        .module("PASSWORD")
                        .dueDate(expiryDate)
                        .overdue(false)
                        .actionRequired("Change your password before " + expiryDate)
                        .link("/profile/change-password")
                        .createdAt(LocalDateTime.now())
                        .build());
            }
        }

        return items;
    }

    // ─────────────────────────────────────────────────────────
    // QMS notifications
    // ─────────────────────────────────────────────────────────

    private List<NotificationItem> buildQmsNotifications(Long userId,
                                                          boolean isManager,
                                                          boolean isQaOfficer,
                                                          LocalDate today) {
        List<NotificationItem> items = new ArrayList<>();

        // 1 — Records assigned to (or raised by and rejected for) the current user
        Stream.of(
                capaRepository.findActiveForUser(userId),
                deviationRepository.findActiveForUser(userId),
                incidentRepository.findActiveForUser(userId),
                changeControlRepository.findActiveForUser(userId),
                marketComplaintRepository.findActiveForUser(userId)
        ).flatMap(List::stream).forEach(r -> {
            String module   = r.getRecordType().name();
            String baseLink = resolveQmsLink(module);
            items.add(buildQmsItem(r, module, baseLink, today));
        });

        // 2 — Manager: all records pending final approval (PENDING_HEAD_QA, PENDING_HOD, PENDING_SITE_HEAD)
        if (isManager) {
            Set<Long> alreadyShown = items.stream()
                    .filter(n -> n.getId() != null)
                    .map(NotificationItem::getId)
                    .collect(Collectors.toSet());

            Stream.of(
                    capaRepository.findByStatusIn(MANAGER_APPROVAL_STATUSES),
                    deviationRepository.findByStatusIn(MANAGER_APPROVAL_STATUSES),
                    incidentRepository.findByStatusIn(MANAGER_APPROVAL_STATUSES),
                    changeControlRepository.findByStatusIn(MANAGER_APPROVAL_STATUSES),
                    marketComplaintRepository.findByStatusIn(MANAGER_APPROVAL_STATUSES)
            ).flatMap(List::stream)
             .filter(r -> !alreadyShown.contains(r.getId()))  // no duplicates
             .forEach(r -> {
                 String module   = r.getRecordType().name();
                 String baseLink = resolveQmsLink(module);
                 items.add(buildApprovalItem(r, module, baseLink, today));
             });
        }

        // 3 — QA Officer: records pending QA review
        if (isQaOfficer && !isManager) {
            Set<Long> alreadyShown = items.stream()
                    .filter(n -> n.getId() != null)
                    .map(NotificationItem::getId)
                    .collect(Collectors.toSet());

            Stream.of(
                    capaRepository.findByStatusIn(QA_REVIEW_STATUSES),
                    deviationRepository.findByStatusIn(QA_REVIEW_STATUSES),
                    incidentRepository.findByStatusIn(QA_REVIEW_STATUSES),
                    changeControlRepository.findByStatusIn(QA_REVIEW_STATUSES),
                    marketComplaintRepository.findByStatusIn(QA_REVIEW_STATUSES)
            ).flatMap(List::stream)
             .filter(r -> !alreadyShown.contains(r.getId()))
             .forEach(r -> {
                 String module   = r.getRecordType().name();
                 String baseLink = resolveQmsLink(module);
                 items.add(buildApprovalItem(r, module, baseLink, today));
             });
        }

        // 4 — Terminal status notifications (REJECTED / CANCELLED / CLOSED)
        //     Notify all users who were involved: raiser, assignee, or approver.
        //     Only shown for records that reached a terminal state within the last TERMINAL_NOTIFY_DAYS.
        Set<Long> alreadyShownIds = items.stream()
                .filter(n -> n.getId() != null)
                .map(NotificationItem::getId)
                .collect(Collectors.toSet());

        LocalDateTime terminalSince = today.minusDays(TERMINAL_NOTIFY_DAYS).atStartOfDay();

        Stream.of(
                capaRepository.findRecentTerminalForUser(userId, terminalSince),
                deviationRepository.findRecentTerminalForUser(userId, terminalSince),
                incidentRepository.findRecentTerminalForUser(userId, terminalSince),
                changeControlRepository.findRecentTerminalForUser(userId, terminalSince),
                marketComplaintRepository.findRecentTerminalForUser(userId, terminalSince)
        ).flatMap(List::stream)
         .filter(r -> !alreadyShownIds.contains(r.getId()))
         .forEach(r -> {
             String module   = r.getRecordType().name();
             String baseLink = resolveQmsLink(module);
             items.add(buildTerminalItem(r, module, baseLink));
         });

        return items;
    }

    /**
     * Positional notification routing — surfaces records to the user based on
     * their structural position in the org tree (HOD of dept, RA member, Site
     * Head, QA Head, QA Reviewer). Complements {@link #buildQmsNotifications}
     * which only handles per-user assignments and the legacy flat-role queues.
     *
     * Without this, a regular dept HOD never gets notified about PENDING_HOD
     * records on their own dept, and HODs invited to comment never see
     * PENDING_DEPT_COMMENT records — both are bugs reported in the field.
     *
     * Routing:
     *   DRAFT (Market Complaint)    → Department Reviewer of complainant's dept
     *                                  (Employee drafts, Reviewer submits per spec)
     *   PENDING_HOD                 → HOD of record's originating department
     *   PENDING_DEPT_COMMENT        → HOD of any dept with a PENDING comment row
     *   PENDING_INVESTIGATION       → QA Reviewer or QA Head
     *                                  (MC: investigation hub; DEV: investigation step)
     *   PENDING_RA_REVIEW           → any member of an RA-typed department
     *   PENDING_QA_REVIEW           → QA Reviewer or QA Head
     *   PENDING_VERIFICATION        → QA Reviewer / QA Head + originating dept HOD
     *                                  (DEV: HOD writes the Investigation Summary)
     *   PENDING_SITE_HEAD           → Site Head
     *   PENDING_HEAD_QA             → QA Head
     *   PENDING_CUSTOMER_COMMENT    → QA Reviewer / QA Head
     *                                  (proxy actor — they paste the customer
     *                                   feedback once the customer responds)
     *   PENDING_VERIFICATION_REVIEW → QA Reviewer / QA Head
     *                                  (CAPA: dual-actor split between dept
     *                                   HOD's verification and QA's review)
     *   PENDING_ATTACHMENTS         → QA Head + originating dept HOD +
     *                                  any member or HOD of an invited
     *                                  department (dept-attachment row
     *                                  with status != APPROVED)
     *   EFFECTIVENESS_PENDING       → originating dept HOD + responsible
     *                                   dept members (CAPA post-closure)
     *   EFFECTIVENESS_REVIEW        → QA Reviewer / QA Head
     *                                  (CAPA post-closure cycle accept/reject)
     */
    private List<NotificationItem> buildPositionalQmsNotifications(User user,
                                                                    LocalDate today,
                                                                    List<NotificationItem> existing) {
        List<NotificationItem> items = new ArrayList<>();
        Set<String> alreadyShown = existing.stream()
                .filter(n -> n.getId() != null && n.getModule() != null)
                .map(n -> n.getModule() + ":" + n.getId())
                .collect(Collectors.toSet());

        boolean isQaHead     = orgSecurityService.isUserQaHead(user);
        boolean isQaReviewer = orgSecurityService.isUserQaReviewer(user);
        boolean isRa         = orgSecurityService.isUserRa(user);
        boolean isSiteHead   = orgSecurityService.isUserSiteHead(user);
        boolean isDeptRev    = Boolean.TRUE.equals(user.getIsDeptReviewer());

        // DRAFT (MC only) → Department Reviewer of the complainant's dept.
        // Other modules don't have a separate "submit" actor — Employee
        // saves DRAFT and submits in one go — so we don't surface DRAFTs
        // to dept reviewers there.
        if (isDeptRev && user.getDepartmentId() != null) {
            Stream.of(marketComplaintRepository.findByStatusIn(List.of(QmsStatus.DRAFT)))
                  .flatMap(List::stream)
                  .filter(r -> user.getDepartmentId().equals(r.getDepartmentId()))
                  .filter(r -> !alreadyShown.contains(r.getRecordType().name() + ":" + r.getId()))
                  .forEach(r -> {
                      String module = r.getRecordType().name();
                      items.add(buildSubmitItem(r, module, resolveQmsLink(module), today));
                      alreadyShown.add(module + ":" + r.getId());
                  });
        }

        // Round-L (2026-06-26): PENDING_REVIEW → dept reviewers of record's
        // originating dept. Surfaces newly-submitted drafts to the four-eyes
        // peer reviewer in the same department.
        addPositionalItems(items, alreadyShown, today,
                List.of(QmsStatus.PENDING_REVIEW),
                r -> r.getDepartmentId() != null
                        && orgSecurityService.isDeptReviewerOfDepartment(user.getId(), r.getDepartmentId()));

        // PENDING_HOD → HOD of record's department
        addPositionalItems(items, alreadyShown, today,
                List.of(QmsStatus.PENDING_HOD),
                r -> r.getDepartmentId() != null
                        && orgSecurityService.isHodOfDepartment(user.getId(), r.getDepartmentId()));

        // PENDING_DEPT_COMMENT → HOD of any dept with a PENDING comment row
        addPositionalItems(items, alreadyShown, today,
                List.of(QmsStatus.PENDING_DEPT_COMMENT),
                r -> isUserHodOfAnyPendingComment(user, r));

        // PENDING_RA_REVIEW → RA users
        if (isRa) {
            addPositionalItems(items, alreadyShown, today,
                    List.of(QmsStatus.PENDING_RA_REVIEW), r -> true);
        }

        // PENDING_QA_REVIEW + PENDING_VERIFICATION + PENDING_INVESTIGATION
        // + PENDING_CUSTOMER_COMMENT + PENDING_VERIFICATION_REVIEW
        // + EFFECTIVENESS_REVIEW
        // → QA Reviewer / QA Head. MC's investigation hub lives at
        // PENDING_INVESTIGATION; the customer-comment branch is proxied by
        // QA (they paste the customer feedback once received). The CAPA
        // verification-review and effectiveness-review queues sit with QA
        // too — the dual-actor verification split + the post-closure
        // effectiveness loop both need QA's attention here.
        if (isQaReviewer || isQaHead) {
            addPositionalItems(items, alreadyShown, today,
                    List.of(QmsStatus.PENDING_QA_REVIEW,
                            QmsStatus.PENDING_INVESTIGATION,
                            QmsStatus.PENDING_CUSTOMER_COMMENT,
                            QmsStatus.PENDING_VERIFICATION_REVIEW,
                            QmsStatus.EFFECTIVENESS_REVIEW),
                    r -> true);
            // PENDING_VERIFICATION is QA's only for Change Control; for CAPA,
            // Deviation and Incident the originating-dept HOD verifies (see
            // WorkflowTransition) and QA comes in at the next step.
            addPositionalItems(items, alreadyShown, today,
                    List.of(QmsStatus.PENDING_VERIFICATION),
                    r -> r.getRecordType() == com.qms.common.enums.QmsRecordType.CHANGE_CONTROL);
        }

        // EFFECTIVENESS_PENDING (CAPA-only) → originating-department HOD +
        // anyone in the responsible dept. The dept-HOD path is the same
        // member-of-record-dept check we use for PENDING_VERIFICATION on
        // Deviation/Incident; for the wider responsible dept we also surface
        // it to anyone whose departmentId matches the record's.
        addPositionalItems(items, alreadyShown, today,
                List.of(QmsStatus.EFFECTIVENESS_PENDING),
                r -> r.getDepartmentId() != null
                        && (orgSecurityService.isHodOfDepartment(user.getId(), r.getDepartmentId())
                            || (user.getDepartmentId() != null
                                && user.getDepartmentId().equals(r.getDepartmentId()))));

        // PENDING_VERIFICATION (Deviation) — also surface to the
        // originating-department HOD because they write the Investigation
        // Summary at this stage. QA already saw it via the block above;
        // the dedup keeps each user seeing the record only once.
        addPositionalItems(items, alreadyShown, today,
                List.of(QmsStatus.PENDING_VERIFICATION),
                r -> r.getRecordType() != com.qms.common.enums.QmsRecordType.CHANGE_CONTROL
                        && r.getDepartmentId() != null
                        && orgSecurityService.isHodOfDepartment(user.getId(), r.getDepartmentId()));

        // DRAFT / REOPENED → the person who raised it still has to finish
        // and submit it (the dashboard counts these as "On you" too).
        Stream.of(
                capaRepository.findByStatusIn(List.of(QmsStatus.DRAFT, QmsStatus.REOPENED)),
                deviationRepository.findByStatusIn(List.of(QmsStatus.DRAFT, QmsStatus.REOPENED)),
                incidentRepository.findByStatusIn(List.of(QmsStatus.DRAFT, QmsStatus.REOPENED)),
                changeControlRepository.findByStatusIn(List.of(QmsStatus.DRAFT, QmsStatus.REOPENED)),
                marketComplaintRepository.findByStatusIn(List.of(QmsStatus.DRAFT, QmsStatus.REOPENED))
        ).flatMap(List::stream)
         .filter(r -> user.getId().equals(r.getRaisedById()))
         .filter(r -> !alreadyShown.contains(r.getRecordType().name() + ":" + r.getId()))
         .forEach(r -> {
             String module = r.getRecordType().name();
             items.add(buildQmsItem(r, module, resolveQmsLink(module), today));
             alreadyShown.add(module + ":" + r.getId());
         });

        // PENDING_ATTACHMENTS routes to three audiences:
        //   1. QA Head — approves each row.
        //   2. Originating-dept HOD — coordinates the uploads on behalf of
        //      the record's home department.
        //   3. Any dept (HOD or member) that has a non-APPROVED row in
        //      qms_department_attachments for this record. This is the
        //      attachment-side equivalent of isUserHodOfAnyPendingComment
        //      we use for PENDING_DEPT_COMMENT, but broader: dept members
        //      can fill an attachment too, not just the HOD.
        if (isQaHead) {
            addPositionalItems(items, alreadyShown, today,
                    List.of(QmsStatus.PENDING_ATTACHMENTS), r -> true);
        }
        addPositionalItems(items, alreadyShown, today,
                List.of(QmsStatus.PENDING_ATTACHMENTS),
                r -> (r.getDepartmentId() != null
                        && orgSecurityService.isHodOfDepartment(user.getId(), r.getDepartmentId()))
                     || isUserInAnyPendingAttachmentDept(user, r));

        // PENDING_SITE_HEAD → Site Head
        if (isSiteHead) {
            addPositionalItems(items, alreadyShown, today,
                    List.of(QmsStatus.PENDING_SITE_HEAD), r -> true);
        }

        // PENDING_HEAD_QA → QA Head
        if (isQaHead) {
            addPositionalItems(items, alreadyShown, today,
                    List.of(QmsStatus.PENDING_HEAD_QA), r -> true);
        }

        return items;
    }

    /**
     * Builds a "submit this draft" notification — surfaced to the
     * Department Reviewer who's responsible for moving Market Complaints
     * out of DRAFT into PENDING_HOD.
     */
    private <T extends QmsRecord> NotificationItem buildSubmitItem(T r, String module,
                                                                     String baseLink,
                                                                     LocalDate today) {
        String moduleLabel = module.replace("_", " ");
        return NotificationItem.builder()
                .id(r.getId())
                .recordNumber(r.getRecordNumber())
                .title(r.getTitle())
                .message(moduleLabel + " " + r.getRecordNumber()
                        + " is in DRAFT and is awaiting submission for HOD review.")
                .severity(NotificationSeverity.WARNING)
                .category(NotificationCategory.QMS)
                .module(module)
                .status(r.getStatus().name())
                .priority(r.getPriority() != null ? r.getPriority().name() : null)
                .dueDate(r.getDueDate())
                .overdue(r.getDueDate() != null && r.getDueDate().isBefore(today))
                .actionRequired("Review the draft and submit it for HOD review")
                .link(baseLink + "/" + r.getId())
                .createdAt(r.getCreatedAt())
                .build();
    }

    /**
     * Helper: pulls records across all 5 sub-modules for the given statuses,
     * filters by the supplied predicate, and adds approval-style notification
     * items for any that haven't already been added (dedup keyed by
     * module + id).
     */
    private void addPositionalItems(List<NotificationItem> sink,
                                     Set<String> alreadyShown,
                                     LocalDate today,
                                     List<QmsStatus> statuses,
                                     java.util.function.Predicate<QmsRecord> matches) {
        Stream.of(
                capaRepository.findByStatusIn(statuses),
                deviationRepository.findByStatusIn(statuses),
                incidentRepository.findByStatusIn(statuses),
                changeControlRepository.findByStatusIn(statuses),
                marketComplaintRepository.findByStatusIn(statuses)
        ).flatMap(List::stream)
         .filter(matches)
         .filter(r -> !alreadyShown.contains(r.getRecordType().name() + ":" + r.getId()))
         .forEach(r -> {
             String module = r.getRecordType().name();
             sink.add(buildApprovalItem(r, module, resolveQmsLink(module), today));
             alreadyShown.add(module + ":" + r.getId());
         });
    }

    /**
     * True when the given user is the HOD of any department that currently
     * holds a PENDING dept-comment row on this record. Drives PENDING_DEPT_COMMENT
     * notifications for the cross-functional review fan-out.
     */
    private boolean isUserHodOfAnyPendingComment(User user, QmsRecord record) {
        if (user == null || user.getId() == null) return false;
        var pendingRows = deptCommentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(
                        record.getRecordType(), record.getId())
                .stream()
                .filter(r -> "PENDING".equalsIgnoreCase(r.getStatus()))
                .toList();
        for (var row : pendingRows) {
            if (orgSecurityService.isHodOfDepartment(user.getId(), row.getDepartmentId())) return true;
        }
        return false;
    }

    /**
     * True when the given user belongs to any department that currently has
     * a non-APPROVED attachment row on this record. Drives PENDING_ATTACHMENTS
     * notifications: any member of an invited department needs to see the
     * record so they can upload the file (the canFill check on the UI side
     * uses the same membership rule).
     */
    private boolean isUserInAnyPendingAttachmentDept(User user, QmsRecord record) {
        if (user == null || user.getId() == null || user.getDepartmentId() == null) return false;
        var openRows = deptAttachmentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(
                        record.getRecordType(), record.getId())
                .stream()
                .filter(r -> !"APPROVED".equalsIgnoreCase(r.getStatus()))
                .toList();
        for (var row : openRows) {
            if (user.getDepartmentId().equals(row.getDepartmentId())) return true;
            // The HOD-of-the-row case is already covered by the dedicated
            // isHodOfDepartment branch in the caller, but include it here
            // too in case the user is the HOD of an invited dept that's
            // different from the record's originating dept.
            if (orgSecurityService.isHodOfDepartment(user.getId(), row.getDepartmentId())) return true;
        }
        return false;
    }

    private <T extends QmsRecord> NotificationItem buildQmsItem(T r, String module,
                                                                  String baseLink, LocalDate today) {
        boolean overdue = r.getDueDate() != null && r.getDueDate().isBefore(today);
        boolean rejected = r.getStatus() == QmsStatus.REJECTED;
        // A DRAFT with resend_count > 0 means the HOD just bounced the
        // record back to the Initiator — surface it as a distinct prompt
        // ("Record sent back for revision") so the Initiator doesn't
        // confuse it with their original DRAFT.
        boolean resent   = r.getStatus() == QmsStatus.DRAFT
                            && r.getResendCount() != null && r.getResendCount() > 0;

        NotificationSeverity severity;
        String actionRequired;

        if (rejected) {
            severity      = NotificationSeverity.WARNING;
            actionRequired = "Record was rejected — review comments and resubmit";
        } else if (resent) {
            severity      = NotificationSeverity.WARNING;
            actionRequired = "HOD sent the record back for revision — review remarks and re-submit";
        } else if (overdue) {
            severity      = NotificationSeverity.CRITICAL;
            actionRequired = "This record is overdue — take action immediately";
        } else if (r.getPriority() == Priority.CRITICAL) {
            severity      = NotificationSeverity.CRITICAL;
            actionRequired = "Critical priority — immediate action required";
        } else if (r.getPriority() == Priority.HIGH) {
            severity      = NotificationSeverity.WARNING;
            actionRequired = "High priority record requires your attention";
        } else {
            severity      = NotificationSeverity.WARNING;
            actionRequired = formatActionForStatus(r.getStatus());
        }

        String msg;
        if (rejected) {
            msg = module.replace("_", " ") + " " + r.getRecordNumber()
                    + " was REJECTED — review the comments and resubmit.";
        } else if (resent) {
            msg = module.replace("_", " ") + " " + r.getRecordNumber()
                    + " was sent back by HOD for revision (resend #" + r.getResendCount() + ")."
                    + (r.getApprovalComments() != null && !r.getApprovalComments().isBlank()
                            ? " HOD said: " + r.getApprovalComments() : "");
        } else {
            msg = module.replace("_", " ") + " " + r.getRecordNumber() + " is " + humanStatus(r.getStatus())
                    + (overdue ? " and is OVERDUE" : "") + ".";
        }

        return NotificationItem.builder()
                .id(r.getId())
                .recordNumber(r.getRecordNumber())
                .title(r.getTitle())
                .message(msg)
                .severity(severity)
                .category(NotificationCategory.QMS)
                .module(module)
                .status(r.getStatus().name())
                .priority(r.getPriority() != null ? r.getPriority().name() : null)
                .dueDate(r.getDueDate())
                .overdue(overdue)
                .actionRequired(actionRequired)
                .link(baseLink + "/" + r.getId())
                .createdAt(r.getCreatedAt())
                .build();
    }

    private <T extends QmsRecord> NotificationItem buildApprovalItem(T r, String module,
                                                                       String baseLink, LocalDate today) {
        boolean overdue = r.getDueDate() != null && r.getDueDate().isBefore(today);
        return NotificationItem.builder()
                .id(r.getId())
                .recordNumber(r.getRecordNumber())
                .title(r.getTitle())
                .message(module.replace("_", " ") + " " + r.getRecordNumber()
                        + " is " + humanStatus(r.getStatus()) + " — pending your approval.")
                .severity(overdue ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING)
                .category(NotificationCategory.QMS)
                .module(module)
                .status(r.getStatus().name())
                .priority(r.getPriority() != null ? r.getPriority().name() : null)
                .dueDate(r.getDueDate())
                .overdue(overdue)
                .actionRequired("Review and approve or reject this "
                        + module.toLowerCase().replace("_", " "))
                .link(baseLink + "/" + r.getId())
                .createdAt(r.getCreatedAt())
                .build();
    }

    /**
     * Builds a notification for a record that has reached a terminal status
     * (REJECTED, CANCELLED, or CLOSED). Shown to all users who were involved
     * in the record (raiser, assignee, approver) for up to TERMINAL_NOTIFY_DAYS days.
     */
    private <T extends QmsRecord> NotificationItem buildTerminalItem(T r, String module,
                                                                      String baseLink) {
        String moduleLabel = module.replace("_", " ");
        NotificationSeverity severity;
        String message;
        String actionRequired;

        switch (r.getStatus()) {
            case REJECTED -> {
                severity      = NotificationSeverity.WARNING;
                message       = moduleLabel + " " + r.getRecordNumber() + " has been REJECTED."
                        + (r.getApprovalComments() != null && !r.getApprovalComments().isBlank()
                                ? " Reason: " + r.getApprovalComments() : " Review comments for details.");
                actionRequired = "Review rejection comments and resubmit or take corrective action";
            }
            case CANCELLED -> {
                severity      = NotificationSeverity.WARNING;
                message       = moduleLabel + " " + r.getRecordNumber() + " has been CANCELLED.";
                actionRequired = "No further action required — record has been cancelled";
            }
            case CLOSED -> {
                severity      = NotificationSeverity.INFO;
                message       = moduleLabel + " " + r.getRecordNumber() + " has been successfully CLOSED.";
                actionRequired = "No further action required — record has been closed";
            }
            default -> {
                severity      = NotificationSeverity.INFO;
                message       = moduleLabel + " " + r.getRecordNumber() + " status changed to " + r.getStatus() + ".";
                actionRequired = "";
            }
        }

        return NotificationItem.builder()
                .id(r.getId())
                .recordNumber(r.getRecordNumber())
                .title(r.getTitle())
                .message(message)
                .severity(severity)
                .category(NotificationCategory.QMS)
                .module(module)
                .status(r.getStatus().name())
                .priority(r.getPriority() != null ? r.getPriority().name() : null)
                .dueDate(r.getDueDate())
                .overdue(false)
                .actionRequired(actionRequired)
                .link(baseLink + "/" + r.getId())
                .createdAt(r.getCreatedAt())
                .build();
    }

    // ─────────────────────────────────────────────────────────
    // DMS notifications
    // ─────────────────────────────────────────────────────────

    private List<NotificationItem> buildDmsNotifications(Long userId,
                                                          boolean canReviewDocuments,
                                                          LocalDate today) {
        List<NotificationItem> items = new ArrayList<>();
        LocalDate warnDate = today.plusDays(DOC_EXPIRY_WARN_DAYS);

        // 1 — Documents I own that are expiring soon
        documentRepository.findExpiringSoonForOwner(userId, today, warnDate).forEach(doc -> {
            long daysLeft = today.until(doc.getExpiryDate(), ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(doc.getId())
                    .recordNumber(doc.getDocNumber())
                    .title(doc.getTitle())
                    .message("Document " + doc.getDocNumber() + " (v" + doc.getVersion()
                            + ") will expire in " + daysLeft + " day(s) on " + doc.getExpiryDate() + ".")
                    .severity(daysLeft <= 7 ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING)
                    .category(NotificationCategory.DMS)
                    .module("DOCUMENT")
                    .status("EFFECTIVE")
                    .dueDate(doc.getExpiryDate())
                    .overdue(false)
                    .actionRequired("Review and renew or supersede the document before it expires")
                    .link("/dms/documents/" + doc.getId())
                    .createdAt(doc.getCreatedAt())
                    .build());
        });

        // 2 — Documents I own that are due for periodic review
        LocalDate reviewWarnDate = today.plusDays(DOC_REVIEW_WARN_DAYS);
        documentRepository.findDueForReviewForOwner(userId, today, reviewWarnDate).forEach(doc -> {
            long daysLeft = today.until(doc.getReviewDate(), ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(doc.getId())
                    .recordNumber(doc.getDocNumber())
                    .title(doc.getTitle())
                    .message("Document " + doc.getDocNumber() + " is due for its periodic review in "
                            + daysLeft + " day(s) on " + doc.getReviewDate() + ".")
                    .severity(NotificationSeverity.WARNING)
                    .category(NotificationCategory.DMS)
                    .module("DOCUMENT")
                    .status("EFFECTIVE")
                    .dueDate(doc.getReviewDate())
                    .overdue(false)
                    .actionRequired("Review the document and revise or reapprove as necessary")
                    .link("/dms/documents/" + doc.getId())
                    .createdAt(doc.getCreatedAt())
                    .build());
        });

        // 3 — Documents pending my approval (UNDER_REVIEW where I am an approver)
        documentApprovalRepository.findPendingByApprover(userId).forEach(approval -> {
            Document doc = approval.getDocument();
            items.add(NotificationItem.builder()
                    .id(doc.getId())
                    .recordNumber(doc.getDocNumber())
                    .title(doc.getTitle())
                    .message("Document " + doc.getDocNumber() + " (v" + doc.getVersion()
                            + ") is awaiting your approval decision.")
                    .severity(NotificationSeverity.WARNING)
                    .category(NotificationCategory.DMS)
                    .module("DOCUMENT_APPROVAL")
                    .status("UNDER_REVIEW")
                    .actionRequired("Review the document and submit your approval or rejection")
                    .link("/dms/documents/" + doc.getId())
                    .createdAt(approval.getCreatedAt())
                    .build());
        });

        // 4 — Assessments pending manual review (for QA managers / trainers)
        if (canReviewDocuments) {
            attemptRepository.findPendingManualReview().forEach(attempt -> {
                Enrollment enr = attempt.getEnrollment();
                items.add(NotificationItem.builder()
                        .id(attempt.getId())
                        .title("Assessment Pending Review: " + enr.getProgram().getTitle())
                        .message(enr.getUserName() + "'s assessment for '"
                                + enr.getProgram().getTitle()
                                + "' requires manual review (submitted: "
                                + (attempt.getSubmittedAt() != null
                                        ? attempt.getSubmittedAt().toLocalDate() : "N/A") + ").")
                        .severity(NotificationSeverity.WARNING)
                        .category(NotificationCategory.LMS)
                        .module("ASSESSMENT_REVIEW")
                        .status("PENDING_REVIEW")
                        .actionRequired("Review the assessment answers and record a pass/fail decision")
                        .link("/lms/assessments/review/" + attempt.getId())
                        .createdAt(attempt.getSubmittedAt())
                        .build());
            });
        }

        return items;
    }

    // ─────────────────────────────────────────────────────────
    // LMS notifications
    // ─────────────────────────────────────────────────────────

    private List<NotificationItem> buildLmsNotifications(Long userId,
                                                          boolean isManager,
                                                          LocalDate today) {
        List<NotificationItem> items = new ArrayList<>();
        LocalDate dueSoonDate = today.plusDays(DUE_SOON_DAYS);
        LocalDate certWarnDate = today.plusDays(CERT_EXPIRY_WARN_DAYS);

        // 1 — Overdue enrollments
        enrollmentRepository.findOverdueForUser(userId, today).forEach(enr -> {
            long daysOverdue = enr.getDueDate().until(today, ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(enr.getId())
                    .title("Training Overdue: " + enr.getProgram().getTitle())
                    .message("Your enrollment in '" + enr.getProgram().getTitle()
                            + "' is " + daysOverdue + " day(s) overdue (was due: " + enr.getDueDate() + ").")
                    .severity(NotificationSeverity.CRITICAL)
                    .category(NotificationCategory.LMS)
                    .module("ENROLLMENT")
                    .status(enr.getStatus().name())
                    .dueDate(enr.getDueDate())
                    .overdue(true)
                    .actionRequired("Complete the training immediately to maintain compliance")
                    .link("/lms/enrollments/" + enr.getId())
                    .createdAt(enr.getCreatedAt())
                    .build());
        });

        // 2 — Enrollments due soon (within DUE_SOON_DAYS)
        enrollmentRepository.findDueSoonForUser(userId, today, dueSoonDate).forEach(enr -> {
            long daysLeft = today.until(enr.getDueDate(), ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(enr.getId())
                    .title("Training Due Soon: " + enr.getProgram().getTitle())
                    .message("Your enrollment in '" + enr.getProgram().getTitle()
                            + "' is due in " + daysLeft + " day(s) on " + enr.getDueDate() + ".")
                    .severity(NotificationSeverity.WARNING)
                    .category(NotificationCategory.LMS)
                    .module("ENROLLMENT")
                    .status(enr.getStatus().name())
                    .dueDate(enr.getDueDate())
                    .overdue(false)
                    .actionRequired("Complete the training before the due date to avoid non-compliance")
                    .link("/lms/enrollments/" + enr.getId())
                    .createdAt(enr.getCreatedAt())
                    .build());
        });

        // 3 — Training certificates expiring soon
        certificateRepository.findExpiringSoonForUser(userId, today, certWarnDate).forEach(cert -> {
            long daysLeft = today.until(cert.getExpiryDate(), ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(cert.getId())
                    .recordNumber(cert.getCertificateNumber())
                    .title("Certificate Expiring: " + cert.getProgramTitle())
                    .message("Your training certificate for '" + cert.getProgramTitle()
                            + "' (Cert# " + cert.getCertificateNumber()
                            + ") expires in " + daysLeft + " day(s) on " + cert.getExpiryDate() + ".")
                    .severity(daysLeft <= 7 ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING)
                    .category(NotificationCategory.LMS)
                    .module("CERTIFICATE")
                    .status("ACTIVE")
                    .dueDate(cert.getExpiryDate())
                    .overdue(false)
                    .actionRequired("Re-enroll and complete the training before the certificate expires")
                    .link("/lms/certificates/" + cert.getId())
                    .createdAt(cert.getIssuedDate() != null ? cert.getIssuedDate().atStartOfDay() : null)
                    .build());
        });

        // 4 — Training certificates that have already expired
        certificateRepository.findExpiredForUser(userId, today).forEach(cert -> {
            items.add(NotificationItem.builder()
                    .id(cert.getId())
                    .recordNumber(cert.getCertificateNumber())
                    .title("Certificate Expired: " + cert.getProgramTitle())
                    .message("Your training certificate for '" + cert.getProgramTitle()
                            + "' expired on " + cert.getExpiryDate()
                            + ". Re-enroll to restore compliance.")
                    .severity(NotificationSeverity.CRITICAL)
                    .category(NotificationCategory.LMS)
                    .module("CERTIFICATE")
                    .status("EXPIRED")
                    .dueDate(cert.getExpiryDate())
                    .overdue(true)
                    .actionRequired("Re-enroll immediately — this certificate has expired")
                    .link("/lms/certificates/" + cert.getId())
                    .createdAt(cert.getIssuedDate() != null ? cert.getIssuedDate().atStartOfDay() : null)
                    .build());
        });

        return items;
    }

    // ─────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────

    private String resolveQmsLink(String module) {
        return switch (module) {
            case "CAPA"             -> "/qms/capa";
            case "DEVIATION"        -> "/qms/deviation";
            case "INCIDENT"         -> "/qms/incident";
            case "CHANGE_CONTROL"   -> "/qms/change-control";
            case "MARKET_COMPLAINT" -> "/qms/market-complaint";
            default                 -> "/qms";
        };
    }

    /** Maps a QmsStatus to a short human-readable label. */
    private String humanStatus(QmsStatus status) {
        return switch (status) {
            case DRAFT                   -> "Draft";
            case PENDING_REVIEW          -> "Pending Peer Review";
            case PENDING_HOD             -> "HOD Assessment Pending";
            case PENDING_QA_REVIEW       -> "Pending QA Review";
            case PENDING_DEPT_COMMENT    -> "Pending Department Comment";
            case PENDING_RA_REVIEW       -> "Pending RA Review";
            case PENDING_SITE_HEAD       -> "Pending Site Head Approval";
            case PENDING_CUSTOMER_COMMENT-> "Pending Customer Comment";
            case PENDING_HEAD_QA         -> "Pending Head of QA Approval";
            case PENDING_INVESTIGATION   -> "Under Investigation";
            case PENDING_ATTACHMENTS     -> "Awaiting Attachments";
            case PENDING_VERIFICATION    -> "Pending Verification";
            case PENDING_VERIFICATION_REVIEW -> "Pending Verification Review";
            case REJECTED                -> "Rejected";
            case CLOSED                  -> "Closed";
            case CANCELLED               -> "Cancelled";
            case REOPENED                -> "Reopened";
            case DEVIATION_SPAWNED       -> "Deviation Spawned";
            case EFFECTIVENESS_PENDING   -> "Effectiveness — Pending Assessment";
            case EFFECTIVENESS_REVIEW    -> "Effectiveness — Pending Review";
            case EFFECTIVENESS_VERIFIED  -> "Effectiveness Verified";
        };
    }

    /** Returns a concise action prompt for a given QMS workflow status. */
    private String formatActionForStatus(QmsStatus status) {
        return switch (status) {
            case DRAFT                   -> "Complete and submit the record for peer review";
            case PENDING_REVIEW          -> "Peer-review the draft and submit to HOD";
            case PENDING_HOD             -> "Awaiting Head of Department approval";
            case PENDING_QA_REVIEW       -> "Awaiting QA team review";
            case PENDING_DEPT_COMMENT    -> "Provide department comment/feedback";
            case PENDING_RA_REVIEW       -> "Awaiting Regulatory Affairs review";
            case PENDING_SITE_HEAD       -> "Awaiting Site Head approval";
            case PENDING_CUSTOMER_COMMENT-> "Awaiting customer comment";
            case PENDING_HEAD_QA         -> "Awaiting Head of QA final decision";
            case PENDING_INVESTIGATION   -> "Complete the investigation and update findings";
            case PENDING_ATTACHMENTS     -> "Upload the required attachments or lab results";
            case PENDING_VERIFICATION    -> "Verify and confirm the corrective actions";
            default                      -> "Review and take appropriate action";
        };
    }
}
