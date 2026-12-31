package com.qms.module.notification.service;

import com.qms.common.enums.QmsStatus;
import com.qms.module.notification.entity.EmailDeliveryLog;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Phase 4 Stage 6B — QMS-workflow email dispatcher. Thin wrapper over
 * {@link EmailNotificationService} that composes the rich-body payload
 * for every workflow event:
 *   - record status changed            → RECORD_STATUS_CHANGED
 *   - record approaching the due date  → RECORD_DUE_SOON
 *   - a user was @-mentioned in a note → COMMENT_MENTION
 *
 * Every call is best-effort — exceptions are swallowed into warn logs
 * because a failed notification must never break a workflow transition
 * or comment post. The delivery-log table carries the audit trail.
 *
 * Deep-link URL is composed as
 *   {{baseUrl}}/<module-path>/{{recordId}}
 * where module-path is derived from the recordType (capa, deviation,
 * change-control, incident, market-complaint). The façade merges
 * baseUrl in automatically.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QmsRecordNotifier {

    private final EmailNotificationService emails;
    private final UserRepository           users;
    private final InAppNotificationService inApp;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    // ── Workflow status change ──

    /** Fired by QmsWorkflowEngine right after applyTransition. */
    public void fireStatusChange(QmsRecord record, QmsStatus previousStatus, String actor) {
        if (record == null) return;
        tellInApp(record, actor);
        if (record.getAssignedToId() == null) return;
        try {
            Optional<User> assignee = users.findById(record.getAssignedToId());
            if (assignee.isEmpty()) return;

            String rtName = record.getRecordType() == null ? "" : record.getRecordType().name();
            String newStatus = record.getStatus() == null ? "" : record.getStatus().name();

            emails.notifyUser("RECORD_STATUS_CHANGED", assignee.get(), Map.of(
                    "recordType",     safe(rtName),
                    "recordNumber",   safe(record.getRecordNumber()),
                    "recordTitle",    safe(record.getTitle()),
                    "category",       safe(record.getCategory()),
                    "previousStatus", previousStatus == null ? "" : previousStatus.name(),
                    "newStatus",      newStatus,
                    "actor",          safe(actor),
                    "deepLink",       deepLink(record)));
        } catch (Exception ex) {
            log.warn("fireStatusChange({} #{}): {}",
                    record.getRecordType(), record.getRecordNumber(), ex.getMessage());
        }
    }

    /** The bell's history: whoever raised the record and whoever it is assigned to, except the person who moved it. */
    private void tellInApp(QmsRecord record, String actor) {
        try {
            Set<Long> to = new LinkedHashSet<>();
            if (record.getRaisedById() != null) to.add(record.getRaisedById());
            if (record.getAssignedToId() != null) to.add(record.getAssignedToId());
            String status = record.getStatus() == null ? "" : record.getStatus().name();
            for (Long id : to) {
                User u = users.findById(id).orElse(null);
                if (u == null || u.getUsername().equals(actor)) continue;
                inApp.enqueue(id, "RECORD_STATUS_CHANGED",
                        com.qms.module.notification.entity.InAppNotification.Severity.INFO,
                        record.getRecordType() == null ? "" : record.getRecordType().name(), record.getId(), record.getRecordNumber(),
                        safe(record.getRecordNumber()) + " → " + status, safe(record.getTitle()), deepLink(record));
            }
        } catch (Exception ex) {
            log.warn("tellInApp({} #{}): {}", record.getRecordType(), record.getRecordNumber(), ex.getMessage());
        }
    }

    // ── Due-soon reminder ──

    /** Fired by RecordOverdueReminderScheduler per in-flight record per day-out threshold. */
    public EmailDeliveryLog fireDueSoon(QmsRecord record, int daysLeft) {
        if (record == null || record.getAssignedToId() == null) return null;
        Optional<User> assignee = users.findById(record.getAssignedToId());
        if (assignee.isEmpty()) return null;
        try {
            LocalDate due = record.getTargetCompletionDate();
            return emails.notifyUser("RECORD_DUE_SOON", assignee.get(), Map.of(
                    "recordType",   safe(record.getRecordType() == null ? "" : record.getRecordType().name()),
                    "recordNumber", safe(record.getRecordNumber()),
                    "recordTitle",  safe(record.getTitle()),
                    "category",     safe(record.getCategory()),
                    "status",       record.getStatus() == null ? "" : record.getStatus().name(),
                    "dueDate",      due == null ? "" : due.toString(),
                    "daysLeft",     String.valueOf(daysLeft),
                    "deepLink",     deepLink(record)));
        } catch (Exception ex) {
            log.warn("fireDueSoon({} #{}): {}",
                    record.getRecordType(), record.getRecordNumber(), ex.getMessage());
            return null;
        }
    }

    // ── @-mention ──

    /**
     * Fired by QmsRecordCommentService.post after a comment is saved — one call
     * per mentioned user id. The excerpt is a trimmed plain-text slice so the
     * email preview is useful without exposing full HTML.
     */
    @Transactional
    public void fireMention(Long mentionedUserId, String recordType, Long recordId,
                            String recordNumber, String excerpt, String actor) {
        if (mentionedUserId == null) return;
        try {
            Optional<User> u = users.findById(mentionedUserId);
            if (u.isEmpty()) return;
            emails.notifyUser("COMMENT_MENTION", u.get(), Map.of(
                    "recordType",   safe(recordType),
                    "recordNumber", safe(recordNumber),
                    "actor",        safe(actor),
                    "excerpt",      trim(excerpt, 240),
                    "deepLink",     deepLinkFor(recordType, recordId)));

            // Phase 4 Stage 6C — also pop the bell for the mentioned user.
            inApp.enqueue(
                    mentionedUserId,
                    "COMMENT_MENTION",
                    com.qms.module.notification.entity.InAppNotification.Severity.INFO,
                    recordType, recordId, recordNumber,
                    safe(actor) + " mentioned you on " + safe(recordNumber),
                    trim(excerpt, 240),
                    deepLinkFor(recordType, recordId));
        } catch (Exception ex) {
            log.warn("fireMention(user={}, {}/{}): {}",
                    mentionedUserId, recordType, recordId, ex.getMessage());
        }
    }

    // ── helpers ──

    private String deepLink(QmsRecord record) {
        return deepLinkFor(record.getRecordType() == null ? "" : record.getRecordType().name(),
                           record.getId());
    }

    private String deepLinkFor(String recordType, Long recordId) {
        String path = switch (recordType == null ? "" : recordType) {
            case "CAPA"              -> "/qms/capa";
            case "DEVIATION"         -> "/qms/deviation";
            case "CHANGE_CONTROL"    -> "/qms/change-control";
            case "INCIDENT"          -> "/qms/incident";
            case "MARKET_COMPLAINT"  -> "/qms/market-complaint";
            default                   -> "/qms";
        };
        return baseUrl + path + (recordId == null ? "" : "/" + recordId);
    }

    private static String safe(String s)                 { return s == null ? "" : s; }
    private static String trim(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
