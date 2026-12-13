package com.qms.module.security.retention.service;

import com.qms.common.exception.AppException;
import com.qms.module.security.retention.entity.RetentionActionLog;
import com.qms.module.security.retention.entity.RetentionPolicy;
import com.qms.module.security.retention.entity.RetentionPolicy.Action;
import com.qms.module.security.retention.repository.RetentionActionLogRepository;
import com.qms.module.security.retention.repository.RetentionPolicyRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 5C — Retention policy enforcement.
 *
 * Admin manages one row per record_type with an action + retention_days.
 * The scheduler (RetentionScheduler) calls {@link #runSweep()} nightly and
 * this service does the per-policy work:
 *
 *   ARCHIVE — flip is_archived = true on rows whose status is terminal
 *             (CLOSED / CANCELLED) and whose closed_date is older than
 *             retention_days.
 *   PURGE   — irreversible hard-delete of the row and its child tables
 *             (comments, attachments, signatures, change log). Reserved
 *             for data that is clearly out of regulatory lookback; use
 *             with care.
 *
 * legal_hold on a policy short-circuits the sweep for that record_type.
 *
 * Record-tables map:
 *   CAPA              → qms_capa
 *   DEVIATION         → qms_deviation
 *   CHANGE_CONTROL    → qms_change_control
 *   INCIDENT          → qms_incident
 *   MARKET_COMPLAINT  → qms_market_complaint
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetentionPolicyService {

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint"
    );

    private final RetentionPolicyRepository     policies;
    private final RetentionActionLogRepository  actionLog;

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public List<RetentionPolicy> list() { return policies.findAllByIsDeletedFalseOrderByRecordTypeAsc(); }

    @Transactional(readOnly = true)
    public RetentionPolicy get(Long id) {
        return policies.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("RetentionPolicy", id));
    }

    @Transactional
    public RetentionPolicy save(RetentionPolicy req) {
        if (req.getRecordType() == null || req.getRetentionDays() == null || req.getAction() == null) {
            throw AppException.badRequest("recordType, retentionDays and action are required.");
        }
        if (req.getRetentionDays() <= 0) {
            throw AppException.badRequest("retentionDays must be positive.");
        }
        if (!TABLES.containsKey(req.getRecordType())) {
            throw AppException.badRequest("Unknown recordType: " + req.getRecordType());
        }
        RetentionPolicy row = policies
                .findByRecordTypeAndIsDeletedFalse(req.getRecordType())
                .orElseGet(RetentionPolicy::new);
        row.setRecordType(req.getRecordType());
        row.setRetentionDays(req.getRetentionDays());
        row.setAction(req.getAction());
        row.setLegalHold(req.isLegalHold());
        row.setNotes(req.getNotes());
        return policies.save(row);
    }

    @Transactional(readOnly = true)
    public List<RetentionActionLog> recentLog() {
        return actionLog.findTop200ByOrderByExecutedAtDesc();
    }

    /**
     * Sweep all non-NOOP policies; return a per-recordType count of actions taken.
     * Legal-hold rows are skipped. Called by {@link RetentionScheduler} daily
     * and by an admin "run now" endpoint for inspection cycles.
     */
    @Transactional
    public Map<String, Integer> runSweep() {
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        for (RetentionPolicy p : policies.findAllByIsDeletedFalseOrderByRecordTypeAsc()) {
            if (p.isLegalHold() || p.getAction() == Action.NOOP) continue;
            String table = TABLES.get(p.getRecordType());
            if (table == null) continue;

            int n = switch (p.getAction()) {
                case ARCHIVE -> archive(table, p);
                case PURGE   -> purge(table, p);
                default      -> 0;
            };
            if (n > 0) {
                log.info("retention sweep: {} {} {} record(s)", p.getAction(), p.getRecordType(), n);
                out.put(p.getRecordType(), n);
            }
        }
        return out;
    }

    private int archive(String table, RetentionPolicy p) {
        var ids = em.createNativeQuery(
                "SELECT id, record_number FROM " + table
              + " WHERE is_deleted = FALSE"
              + "   AND is_archived = FALSE"
              + "   AND status IN ('CLOSED','CANCELLED')"
              + "   AND closed_date IS NOT NULL"
              + "   AND closed_date < (CURRENT_DATE - :days * INTERVAL '1 day')")
                .setParameter("days", p.getRetentionDays())
                .getResultList();

        for (Object row : ids) {
            Object[] arr = (Object[]) row;
            Long id = ((Number) arr[0]).longValue();
            String num = arr[1] == null ? null : arr[1].toString();
            em.createNativeQuery("UPDATE " + table + " SET is_archived = TRUE, updated_at = NOW() WHERE id = :id")
              .setParameter("id", id).executeUpdate();
            actionLog.save(RetentionActionLog.builder()
                    .recordType(p.getRecordType())
                    .recordId(id)
                    .recordNumber(num)
                    .action(RetentionActionLog.Action.ARCHIVE)
                    .policyId(p.getId())
                    .build());
        }
        return ids.size();
    }

    private int purge(String table, RetentionPolicy p) {
        var ids = em.createNativeQuery(
                "SELECT id, record_number FROM " + table
              + " WHERE is_deleted = FALSE"
              + "   AND status IN ('CLOSED','CANCELLED')"
              + "   AND closed_date IS NOT NULL"
              + "   AND closed_date < (CURRENT_DATE - :days * INTERVAL '1 day')")
                .setParameter("days", p.getRetentionDays())
                .getResultList();

        for (Object row : ids) {
            Object[] arr = (Object[]) row;
            Long id = ((Number) arr[0]).longValue();
            String num = arr[1] == null ? null : arr[1].toString();
            // Log BEFORE delete — once the row is gone there's no second chance.
            actionLog.save(RetentionActionLog.builder()
                    .recordType(p.getRecordType())
                    .recordId(id)
                    .recordNumber(num)
                    .action(RetentionActionLog.Action.PURGE)
                    .policyId(p.getId())
                    .build());
            // Cascade through dependent tables — order matters.
            em.createNativeQuery("DELETE FROM qms_record_change_log WHERE record_type = :t AND record_id = :id")
              .setParameter("t", p.getRecordType()).setParameter("id", id).executeUpdate();
            em.createNativeQuery("DELETE FROM qms_esignatures WHERE record_type = :t AND record_id = :id")
              .setParameter("t", p.getRecordType()).setParameter("id", id).executeUpdate();
            em.createNativeQuery("DELETE FROM " + table + " WHERE id = :id")
              .setParameter("id", id).executeUpdate();
        }
        return ids.size();
    }
}
