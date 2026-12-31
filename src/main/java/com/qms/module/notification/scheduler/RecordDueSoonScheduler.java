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
import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 6B — nightly "record due soon" reminder sweep.
 *
 * Runs at 07:00 app-timezone. For every in-flight QMS record (CAPA /
 * Deviation / Change Control / Incident / Market Complaint) whose
 * target completion date falls within the warn-day thresholds and
 * whose status is not already terminal, fires the RECORD_DUE_SOON
 * email to the current assignee.
 *
 * Idempotent-per-day via the existing email_delivery_log table: a
 * second sweep on the same calendar day for the same (recipient,
 * template, recordNumber) is silently skipped. No new table.
 *
 * Thresholds are configurable:
 *   qms.notify.due-soon.days = "15,7,1"   (default)
 * One email per crossed threshold per day — hitting both 7-day and
 * 1-day would be rare (needs a 6-day flat scan window) but the
 * idempotency check prevents dupes within a day.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf(Product.QMS)
public class RecordDueSoonScheduler {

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

    @Value("${qms.notify.due-soon.days:15,7,1}")
    private String thresholdCsv;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    @Scheduled(cron = "0 0 7 * * *", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void sweep() {
        List<Integer> thresholds = parseThresholds();
        LocalDate today = LocalDate.now();
        int fired = 0;
        for (int daysOut : thresholds) {
            LocalDate target = today.plusDays(daysOut);
            for (Map.Entry<String, String> e : TABLES.entrySet()) {
                fired += sweepOne(e.getKey(), e.getValue(), target, daysOut);
            }
        }
        if (fired > 0) log.info("due-soon sweep: {} email(s) dispatched", fired);
    }

    @SuppressWarnings("unchecked")
    private int sweepOne(String recordType, String table, LocalDate target, int daysOut) {
        List<Object[]> rows = em.createNativeQuery(
                "SELECT id, record_number, title, category, status, assigned_to_id, target_completion_date"
              + "  FROM " + table
              + " WHERE is_deleted = FALSE"
              + "   AND status NOT IN ('CLOSED','CANCELLED','REJECTED','DEVIATION_SPAWNED')"
              + "   AND assigned_to_id IS NOT NULL"
              + "   AND target_completion_date = :target")
                .setParameter("target", target)
                .getResultList();

        int sent = 0;
        LocalDateTime dayStart = LocalDate.now().atStartOfDay();
        for (Object[] r : rows) {
            Long   id          = ((Number) r[0]).longValue();
            String recordNo    = r[1] == null ? "" : r[1].toString();
            String title       = r[2] == null ? "" : r[2].toString();
            String category    = r[3] == null ? "" : r[3].toString();
            String status      = r[4] == null ? "" : r[4].toString();
            Long   assigneeId  = ((Number) r[5]).longValue();
            Object dueRaw      = r[6];

            // Idempotency — did we already send RECORD_DUE_SOON for this
            // record to this user today? The delivery-log's subject
            // embeds the record number, so a subject-contains match is
            // the cheapest guard without a new column.
            boolean alreadySent = deliveryLog
                    .findAllByRecipientUserIdOrderByDispatchedAtDesc(assigneeId).stream()
                    .anyMatch(d -> "RECORD_DUE_SOON".equals(d.getTemplateCode())
                                && d.getSubject() != null
                                && d.getSubject().contains(recordNo)
                                && d.getDispatchedAt() != null
                                && !d.getDispatchedAt().isBefore(dayStart));
            if (alreadySent) continue;

            User u = users.findById(assigneeId).orElse(null);
            if (u == null) continue;

            emails.notifyUser("RECORD_DUE_SOON", u, Map.of(
                    "recordType",   recordType,
                    "recordNumber", recordNo,
                    "recordTitle",  title,
                    "category",     category,
                    "status",       status,
                    "dueDate",      dueRaw == null ? "" : dueRaw.toString(),
                    "daysLeft",     String.valueOf(daysOut),
                    "deepLink",     baseUrl + modulePath(recordType) + "/" + id));
            sent++;
        }
        return sent;
    }

    private List<Integer> parseThresholds() {
        try {
            return java.util.Arrays.stream(thresholdCsv.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty())
                    .map(Integer::parseInt)
                    .filter(n -> n > 0)
                    .toList();
        } catch (NumberFormatException ex) {
            log.warn("qms.notify.due-soon.days malformed ({}); using default 15,7,1", thresholdCsv);
            return List.of(15, 7, 1);
        }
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
