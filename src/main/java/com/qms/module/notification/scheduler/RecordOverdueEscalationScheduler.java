package com.qms.module.notification.scheduler;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.module.notification.repository.EmailDeliveryLogRepository;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 8H — nightly "record overdue" escalation sweep.
 *
 * Runs at 07:30 app-timezone (just after {@link RecordDueSoonScheduler}
 * at 07:00 so the two sweeps complete in sequence). For every QMS
 * record whose target_completion_date has passed and whose status is
 * not terminal, fires RECORD_OVERDUE_ESCALATION to:
 *   1. the assignee  (recipientRole = "the record owner");
 *   2. their reporting_manager, if set (recipientRole = "the record
 *      owner's reporting manager").
 *
 * Idempotent-per-day: delivery-log subject carries the record number,
 * and the subject-contains + same-day check mirrors the due-soon
 * scheduler so a second run in the same day is a no-op.
 *
 * The reporting_manager FK lives on the user table — see
 * {@link User#getReportingManagerId()} — and may be null (e.g. CEO).
 * In that case only the assignee is notified.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf(Product.QMS)
public class RecordOverdueEscalationScheduler {

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint"
    );

    @PersistenceContext
    private EntityManager em;

    private final EmailDeliveryLogRepository deliveryLog;
    private final EmailNotificationService   emails;
    private final UserRepository             users;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    @Scheduled(cron = "${qms.notify.overdue-cron:0 30 7 * * *}",
               zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void sweep() {
        LocalDate today = LocalDate.now();
        int fired = 0;
        for (Map.Entry<String, String> e : TABLES.entrySet()) {
            fired += sweepOne(e.getKey(), e.getValue(), today);
        }
        if (fired > 0) log.info("overdue-escalation sweep: {} email(s) dispatched", fired);
    }

    @SuppressWarnings("unchecked")
    private int sweepOne(String recordType, String table, LocalDate today) {
        List<Object[]> rows = em.createNativeQuery(
                "SELECT id, record_number, title, category, status, assigned_to_id, target_completion_date"
              + "  FROM " + table
              + " WHERE is_deleted = FALSE"
              + "   AND status NOT IN ('CLOSED','CANCELLED','REJECTED','DEVIATION_SPAWNED')"
              + "   AND assigned_to_id IS NOT NULL"
              + "   AND target_completion_date IS NOT NULL"
              + "   AND target_completion_date < :today")
                .setParameter("today", today)
                .getResultList();

        int sent = 0;
        LocalDateTime dayStart = today.atStartOfDay();
        for (Object[] r : rows) {
            Long   id         = ((Number) r[0]).longValue();
            String recordNo   = r[1] == null ? "" : r[1].toString();
            String title      = r[2] == null ? "" : r[2].toString();
            String category   = r[3] == null ? "" : r[3].toString();
            String status     = r[4] == null ? "" : r[4].toString();
            Long   assigneeId = ((Number) r[5]).longValue();
            Object dueRaw     = r[6];

            long daysOverdue = (dueRaw == null)
                    ? 0
                    : ChronoUnit.DAYS.between(java.time.LocalDate.parse(dueRaw.toString()), today);
            if (daysOverdue < 1) continue; // same-day: handled by due-soon sweep

            User assignee = users.findById(assigneeId).orElse(null);
            if (assignee == null) continue;

            Map<String, Object> ctx = baseContext(recordType, recordNo, title,
                    assignee.getFullName(), category, status, dueRaw, daysOverdue,
                    baseUrl + modulePath(recordType) + "/" + id);

            sent += fireIfFresh(assignee, recordNo, dayStart, ctx, "the record owner");

            Long managerId = assignee.getReportingManagerId();
            if (managerId != null && !managerId.equals(assigneeId)) {
                User manager = users.findById(managerId).orElse(null);
                if (manager != null) {
                    sent += fireIfFresh(manager, recordNo, dayStart, ctx,
                            "the record owner's reporting manager");
                }
            }
        }
        return sent;
    }

    private int fireIfFresh(User recipient, String recordNo, LocalDateTime dayStart,
                            Map<String, Object> baseCtx, String recipientRole) {
        boolean alreadySent = deliveryLog
                .findAllByRecipientUserIdOrderByDispatchedAtDesc(recipient.getId()).stream()
                .anyMatch(d -> "RECORD_OVERDUE_ESCALATION".equals(d.getTemplateCode())
                            && d.getSubject() != null
                            && d.getSubject().contains(recordNo)
                            && d.getDispatchedAt() != null
                            && !d.getDispatchedAt().isBefore(dayStart));
        if (alreadySent) return 0;

        java.util.HashMap<String, Object> ctx = new java.util.HashMap<>(baseCtx);
        ctx.put("recipientRole", recipientRole);
        emails.notifyUser("RECORD_OVERDUE_ESCALATION", recipient, ctx);
        return 1;
    }

    private static Map<String, Object> baseContext(String recordType, String recordNo,
                                                    String title, String assigneeName,
                                                    String category, String status,
                                                    Object dueRaw, long daysOverdue, String deepLink) {
        return Map.of(
                "recordType",   recordType,
                "recordNumber", recordNo,
                "recordTitle",  title,
                "assigneeName", assigneeName == null ? "" : assigneeName,
                "category",     category,
                "status",       status,
                "dueDate",      dueRaw == null ? "" : dueRaw.toString(),
                "daysOverdue",  String.valueOf(daysOverdue),
                "deepLink",     deepLink);
    }

    private static String modulePath(String recordType) {
        return switch (recordType) {
            case "CAPA"              -> "/qms/capa";
            case "DEVIATION"         -> "/qms/deviation";
            case "CHANGE_CONTROL"    -> "/qms/change-control";
            case "INCIDENT"          -> "/qms/incident";
            case "MARKET_COMPLAINT"  -> "/qms/market-complaint";
            default                   -> "/qms";
        };
    }
}
