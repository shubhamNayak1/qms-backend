package com.qms.module.qms.overview;

import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.module.notification.dto.NotificationCategory;
import com.qms.module.notification.dto.NotificationItem;
import com.qms.module.notification.dto.NotificationSeverity;
import com.qms.module.notification.service.BellSource;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.changecontrol.repository.ChangeControlRepository;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.complaint.repository.MarketComplaintRepository;
import com.qms.module.qms.deviation.repository.DeviationRepository;
import com.qms.module.qms.incident.repository.IncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Quality records on the bell: assigned to me, waiting for me, and recently finished ones I took part in. */
@Component
@Order(1)
@RequiredArgsConstructor
public class QmsBell implements BellSource {

    private static final int TERMINAL_NOTIFY_DAYS = 30;  // finished records stay on the bell this long

    private final QmsAccess access;
    private final CapaRepository               capaRepository;
    private final DeviationRepository          deviationRepository;
    private final IncidentRepository           incidentRepository;
    private final ChangeControlRepository      changeControlRepository;
    private final MarketComplaintRepository    marketComplaintRepository;
    private final com.qms.module.qms.investigation.InvestigationRepository investigations;
    private final com.qms.module.qms.common.service.QmsRecordLookupService records;
    private final com.qms.module.qms.common.repository.QmsDepartmentActionItemRepository actions;
    private final com.qms.module.qms.duty.RecordDuties duties;
    private final com.qms.module.qms.qrm.repository.RiskRepository risks;
    private final com.qms.module.qms.register.RegisterAccess registers;
    private final com.qms.module.qms.register.RegisterDates registerDates;

    /** Statuses that require a manager / QA-officer to act (approval queue). */
    private static final List<QmsStatus> MANAGER_APPROVAL_STATUSES = List.of(
            QmsStatus.PENDING_HEAD_QA,
            QmsStatus.PENDING_HOD,
            QmsStatus.PENDING_SITE_HEAD
    );

    /** Statuses in which a record waits for somebody. */
    private static final List<QmsStatus> WAITING_STATUSES = Arrays.stream(QmsStatus.values())
            .filter(s -> s.name().startsWith("PENDING_") || s == QmsStatus.DRAFT || s == QmsStatus.REOPENED
                    || s == QmsStatus.EFFECTIVENESS_PENDING || s == QmsStatus.EFFECTIVENESS_REVIEW)
            .toList();

    private static final List<QmsStatus> QA_REVIEW_STATUSES = List.of(
            QmsStatus.PENDING_QA_REVIEW,
            QmsStatus.PENDING_DEPT_COMMENT,
            QmsStatus.PENDING_RA_REVIEW
    );

    @Override
    public List<NotificationItem> items(Reader r) {
        // The blanket approval queues predate the org structure. They are only for
        // old single-role users without a position: everyone else gets just the
        // records that really wait for them, the same rule as the dashboard's "On you".
        boolean managerQueue = r.has("QA_MANAGER") && !r.qaHead() && !r.siteHead();
        boolean qaQueue = r.has("QA_OFFICER") && !r.qaReviewer();
        List<NotificationItem> items = new ArrayList<>(buildQmsNotifications(r.id(), managerQueue, qaQueue, r.today()));
        items.addAll(buildPositionalQmsNotifications(r.today(), items));
        items.addAll(investigations(r.id(), r.today()));
        items.addAll(actionPlans(r.today()));
        items.addAll(duties(r.today()));
        items.addAll(seriousRisks());
        items.addAll(registerDates(r.today()));
        return items;
    }

    /** Action plans of the person's department that are late or due within a week. */
    private List<NotificationItem> actionPlans(LocalDate today) {
        var me = access.me();
        if (me.systemAccount() || me.departments().isEmpty()) return List.of();
        List<NotificationItem> items = new ArrayList<>();
        for (Object[] row : actions.findDueFor(me.departments(), today.plusDays(7))) {
            var a = (com.qms.module.qms.common.entity.QmsDepartmentActionItem) row[0];
            var c = (com.qms.module.qms.common.entity.QmsDepartmentComment) row[1];
            if (!me.has(c.getRecordType(), QmsAction.DEPT_COMMENT)) continue;
            QmsRecord r = records.findByTypeAndId(c.getRecordType(), c.getRecordId());
            if (QmsAccess.isFinished(r.getStatus())) continue;
            LocalDate due = a.getExtensionDate() != null ? a.getExtensionDate() : a.getTargetDate();
            boolean late = due.isBefore(today);
            String type = c.getRecordType().name(), number = String.format("AI-%06d", a.getId());
            items.add(NotificationItem.builder().id(r.getId()).recordNumber(r.getRecordNumber()).title(r.getTitle())
                    .message("Action plan " + number + " of " + r.getRecordNumber() + (late ? " is late." : " is due soon."))
                    .severity(late ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING).category(NotificationCategory.QMS)
                    .module(type).status(r.getStatus().name()).dueDate(due).overdue(late)
                    .actionRequired(late ? "Take an extension, then complete the action" : "Complete the action")
                    .link(resolveQmsLink(type) + "/" + r.getId()).createdAt(a.getCreatedAt()).build());
        }
        return items;
    }

    /** Notices and reports this person has to give, and temporary changes that are over or end within a week. */
    private List<NotificationItem> duties(LocalDate today) {
        var me = access.me();
        if (me.systemAccount()) return List.of();
        List<NotificationItem> items = new ArrayList<>();
        duties.allOpen().forEach((r, open) -> open.forEach(d -> {
            if (!com.qms.module.qms.duty.RecordDuties.may(me, r, d.key())) return;
            if (d.key().waitsForItsDate() && (d.due() == null || d.due().isAfter(today.plusDays(7)))) return;
            boolean late = d.due() != null && d.due().isBefore(today);
            String type = r.getRecordType().name();
            items.add(NotificationItem.builder().id(r.getId()).recordNumber(r.getRecordNumber()).title(r.getTitle())
                    .message(d.text() + ": " + r.getRecordNumber() + (late ? ". This is late." : "."))
                    .severity(late ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING).category(NotificationCategory.QMS)
                    .module(type).status(r.getStatus().name()).dueDate(d.due()).overdue(late)
                    .actionRequired(d.key() == com.qms.module.qms.duty.RecordDuties.Key.EFFECT_CAPA ? "Raise the CAPA" : "Record it under Still to do").link(resolveQmsLink(type) + "/" + r.getId()).createdAt(r.getUpdatedAt()).build());
        }));
        return items;
    }

    /** High and critical risks nobody has decided on yet, for whoever decides. */
    private List<NotificationItem> seriousRisks() {
        if (!registers.may("RISK_REVIEW")) return List.of();
        return risks.findAllByIsDeletedFalseAndRpnGreaterThanEqualAndStatusInOrderByRpnDesc(com.qms.module.qms.qrm.service.RiskScoring.SERIOUS,
                        List.of(com.qms.module.qms.qrm.entity.Risk.Status.OPEN, com.qms.module.qms.qrm.entity.Risk.Status.MITIGATING)).stream().map(k -> NotificationItem.builder().id(k.getId()).recordNumber(k.getRiskNumber()).title(k.getTitle())
                .message(com.qms.common.util.CodeWords.of(k.getRiskLevel()) + " risk, RPN " + k.getRpn() + ": " + k.getRiskNumber() + ".")
                .severity(k.getRiskLevel() == com.qms.module.qms.qrm.entity.Risk.RiskLevel.CRITICAL ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING)
                .category(NotificationCategory.QMS).module("REGISTER_RISK").status(k.getStatus().name())
                .actionRequired("Check the measures and decide").link("/qms/registers/risk").createdAt(k.getCreatedAt()).build()).toList();
    }

    /** Dates of the quality registers that are near or past, one line for each kind of date. */
    private List<NotificationItem> registerDates(LocalDate today) {
        var me = access.me();
        if (me.systemAccount()) return List.of();
        Map<String, List<com.qms.module.qms.register.RegisterDates.Due>> mine = new java.util.LinkedHashMap<>();
        for (var d : registerDates.until(today.plusDays(7))) if (registerDates.isMine(d)) mine.computeIfAbsent(d.what(), k -> new ArrayList<>()).add(d);
        List<NotificationItem> items = new ArrayList<>();
        mine.forEach((what, list) -> {
            var first = list.get(0);   // the earliest
            boolean late = first.due().isBefore(today);
            String names = list.stream().limit(3).map(d -> d.number() + " " + d.name()).collect(Collectors.joining(", ")) + (list.size() > 3 ? " and " + (list.size() - 3) + " more" : "");
            items.add(NotificationItem.builder().title(what).message(names + (late ? ". This is late." : "."))
                    .severity(late ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING).category(NotificationCategory.QMS)
                    .module("REGISTER_" + first.register().name()).status(late ? "OVERDUE" : "DUE").dueDate(first.due()).overdue(late)
                    .actionRequired("Record it in the register").link("/qms/registers/" + first.register().name().toLowerCase()).createdAt(first.due().atStartOfDay()).build());
        });
        return items;
    }

    /** Investigations this person leads or takes part in, until they are finished. */
    private List<NotificationItem> investigations(Long userId, LocalDate today) {
        List<NotificationItem> items = new ArrayList<>();
        for (var i : investigations.findOpenFor(userId)) {
            QmsRecord r = records.findByTypeAndId(i.getRecordType(), i.getRecordId());
            if (QmsAccess.isFinished(r.getStatus())) continue;
            boolean late = i.getDueOn().isBefore(today);
            String type = i.getRecordType().name();
            items.add(NotificationItem.builder().id(r.getId()).recordNumber(r.getRecordNumber()).title(r.getTitle())
                    .message("You are on the investigation team of " + r.getRecordNumber() + (late ? ", which is late." : "."))
                    .severity(late ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING).category(NotificationCategory.QMS)
                    .module(type).status(r.getStatus().name()).dueDate(i.getDueOn()).overdue(late)
                    .actionRequired("Finish the investigation").link(resolveQmsLink(type) + "/" + r.getId()).createdAt(i.getCreatedAt()).build());
        }
        return items;
    }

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
     * Records waiting for this person: those at a stage they hold the QMS
     * permission for (see QmsActor.isNext), so giving or taking a permission
     * changes what they are asked to do. Records already listed by the
     * assignment-based items are left out.
     */
    private List<NotificationItem> buildPositionalQmsNotifications(LocalDate today,
                                                                    List<NotificationItem> existing) {
        Set<String> alreadyShown = existing.stream()
                .filter(n -> n.getId() != null && n.getModule() != null)
                .map(n -> n.getModule() + ":" + n.getId())
                .collect(Collectors.toSet());

        var me = access.me();
        var open = access.openWork();
        List<NotificationItem> items = new ArrayList<>();
        Stream.of(
                capaRepository.findByStatusIn(WAITING_STATUSES),
                deviationRepository.findByStatusIn(WAITING_STATUSES),
                incidentRepository.findByStatusIn(WAITING_STATUSES),
                changeControlRepository.findByStatusIn(WAITING_STATUSES),
                marketComplaintRepository.findByStatusIn(WAITING_STATUSES)
        ).flatMap(List::stream)
         .map(r -> (QmsRecord) r)
         .filter(r -> !open.restsUntilCheck(r.getRecordType(), r.getStatus(), r.getId()))
         .filter(r -> me.isNext(r.getRecordType(), r.getStatus(), r.getDepartmentId(), r.getRaisedById(), r.getAssignedToId(),
                 open.commentsOn(r.getRecordType(), r.getId()), open.filesOn(r.getRecordType(), r.getId()), open.workersOn(r.getRecordType(), r.getId())))
         .filter(r -> alreadyShown.add(r.getRecordType().name() + ":" + r.getId()))
         .forEach(r -> {
             String module = r.getRecordType().name();
             boolean draft = r.getStatus() == QmsStatus.DRAFT || r.getStatus() == QmsStatus.REOPENED;
             items.add(draft ? buildQmsItem(r, module, resolveQmsLink(module), today)
                             : buildApprovalItem(r, module, resolveQmsLink(module), today));
         });
        return items;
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
            case PENDING_CLOSURE         -> "Pending Closure by the Initiator";
            case PENDING_CLOSURE_HOD     -> "Pending HOD Closure";
            case PENDING_FINAL_CLOSURE   -> "Pending Final Closure by Head QA";
            case REJECTED                -> "Rejected";
            case CLOSED                  -> "Closed";
            case CANCELLED               -> "Cancelled";
            case REOPENED                -> "Reopened";
            case DEVIATION_SPAWNED       -> "Deviation Spawned";
            case EFFECTIVENESS_PENDING   -> "Effectiveness — Pending Assessment";
            case EFFECTIVENESS_REVIEW    -> "Effectiveness — Pending Review";
            case EFFECTIVENESS_VERIFIED  -> "Effectiveness Verified";
            case EFFECTIVENESS_FAILED    -> "Not Effective — Follow-up CAPA";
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
            case PENDING_CLOSURE         -> "All actions are done: start the closure";
            case PENDING_CLOSURE_HOD     -> "Confirm the closure of your department's change";
            case PENDING_FINAL_CLOSURE   -> "Review and close the record";
            default                      -> "Review and take appropriate action";
        };
    }
}
