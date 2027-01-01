package com.qms.module.notification.service;

import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.notify.QmsTurn;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tells people about a quality record: the bell's history here, the mails in
 * QmsMails once the change is saved. A failed message never breaks a workflow
 * step or a comment.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QmsRecordNotifier {

    private final EmailNotificationService emails;
    private final UserRepository           users;
    private final InAppNotificationService inApp;
    private final ApplicationEventPublisher events;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    // ── Workflow status change ──

    /** Called by QmsWorkflowEngine right after a move. */
    public void fireStatusChange(QmsRecord record, QmsStatus previousStatus, String actor) {
        if (record == null) return;
        tellInApp(record, actor);
        events.publishEvent(QmsTurn.moved(record, previousStatus, actor));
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
