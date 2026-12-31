package com.qms.module.qms.dashboard.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * Phase 4 Stage 6D — Dashboard status buckets per module.
 *
 * Groups the ~15 workflow statuses a QMS record can hold into one of
 * eight buckets the dashboard card renders:
 *   INITIATED   — draft / peer review / HOD
 *   DEPT_REVIEW — department comment / attachments
 *   QA_REVIEW   — QA evaluation / investigation
 *   CFT_REVIEW  — cross-functional (RA / customer / site head)
 *   QA_APPROVAL — final Head-QA signoff
 *   CLOSURE     — verification + effectiveness check
 *   EXTENSION   — target-date extension pending
 *   OVERDUE     — any non-terminal row past target_completion_date
 *
 * Returned as a Map&lt;bucket, long&gt; per record type so one call paints
 * one card per module. The {@code scope} parameter decides whether
 * counts are user-scoped ({@code mine} = assigned_to_id = caller) or
 * system-wide ({@code all} — QA role required).
 *
 * Cheap native SQL (one GROUP BY scan + one COUNT per table). No new
 * table, no new index — reads existing status + assigned_to_id +
 * target_completion_date columns.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StatusBucketService {

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint");

    /** Status-to-bucket map, applied the same way across all 5 tables. */
    private static final Map<String, String> BUCKET_FOR_STATUS = Map.ofEntries(
            Map.entry("DRAFT",                       "INITIATED"),
            Map.entry("PENDING_REVIEW",              "INITIATED"),
            Map.entry("PENDING_HOD",                 "INITIATED"),
            Map.entry("PENDING_DEPT_COMMENT",        "DEPT_REVIEW"),
            Map.entry("PENDING_ATTACHMENTS",         "DEPT_REVIEW"),
            Map.entry("PENDING_QA_REVIEW",           "QA_REVIEW"),
            Map.entry("PENDING_INVESTIGATION",       "QA_REVIEW"),
            Map.entry("PENDING_RA_REVIEW",           "CFT_REVIEW"),
            Map.entry("PENDING_SITE_HEAD",           "CFT_REVIEW"),
            Map.entry("PENDING_CUSTOMER_COMMENT",    "CFT_REVIEW"),
            Map.entry("PENDING_HEAD_QA",             "QA_APPROVAL"),
            Map.entry("PENDING_VERIFICATION",        "CLOSURE"),
            Map.entry("PENDING_CLOSURE",             "CLOSURE"),
            Map.entry("PENDING_CLOSURE_HOD",         "CLOSURE"),
            Map.entry("PENDING_FINAL_CLOSURE",       "CLOSURE"),
            Map.entry("PENDING_VERIFICATION_REVIEW", "CLOSURE"),
            Map.entry("EFFECTIVENESS_PENDING",       "CLOSURE"),
            Map.entry("EFFECTIVENESS_REVIEW",        "CLOSURE"),
            Map.entry("EXTENSION_PENDING",           "EXTENSION"),
            Map.entry("EXTENSION_REVIEW",            "EXTENSION"));

    private static final List<String> BUCKETS = List.of(
            "INITIATED","DEPT_REVIEW","QA_REVIEW","CFT_REVIEW",
            "QA_APPROVAL","CLOSURE","EXTENSION","OVERDUE");

    @PersistenceContext
    private EntityManager em;

    private final OrgSecurityService orgSecurity;
    private final com.qms.module.qms.common.access.QmsAccess access;

    /** One record type, {@code mine} or {@code all} scope. */
    @Transactional(readOnly = true)
    public Map<String, Long> bucketsFor(String recordType, String scope) {
        String table = TABLES.get(recordType == null ? "" : recordType.toUpperCase());
        if (table == null) throw AppException.badRequest("Unknown recordType: " + recordType);

        boolean mineOnly = resolveMineOnly(scope, com.qms.module.qms.common.access.QmsAccess.typeOf(recordType));
        Long me = mineOnly ? currentUserId() : null;

        Map<String, Long> out = new LinkedHashMap<>();
        BUCKETS.forEach(b -> out.put(b, 0L));

        String baseFilter =
                " WHERE is_deleted = FALSE"
              + "   AND status NOT IN ('CLOSED','CANCELLED','REJECTED','DEVIATION_SPAWNED')"
              + (mineOnly ? "   AND assigned_to_id = :uid" : "");

        var byStatusQuery = em.createNativeQuery(
                "SELECT status, COUNT(*) FROM " + table + baseFilter + " GROUP BY status");
        if (mineOnly) byStatusQuery.setParameter("uid", me);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = byStatusQuery.getResultList();
        for (Object[] r : rows) {
            String status = r[0] == null ? "" : r[0].toString();
            long   n      = ((Number) r[1]).longValue();
            String bucket = BUCKET_FOR_STATUS.get(status);
            if (bucket != null) out.merge(bucket, n, Long::sum);
        }

        // Overdue is cross-cutting — a record can be in any non-terminal
        // bucket AND past its target date. The bucket card deliberately
        // double-counts the record so overdue work stands out.
        var overdueQuery = em.createNativeQuery(
                "SELECT COUNT(*) FROM " + table + baseFilter
              + "   AND target_completion_date IS NOT NULL"
              + "   AND target_completion_date < :today");
        if (mineOnly) overdueQuery.setParameter("uid", me);
        overdueQuery.setParameter("today", LocalDate.now());
        long overdue = ((Number) overdueQuery.getSingleResult()).longValue();
        out.put("OVERDUE", overdue);

        return out;
    }

    /** All 5 record types, one call — for the dashboard home page. */
    @Transactional(readOnly = true)
    public Map<String, Map<String, Long>> bucketsAllModules(String scope) {
        // Resolve once so the authz check (for scope=all) happens before
        // any SQL runs, even if the first bucketsFor would have thrown.
        resolveMineOnly(scope, null);
        Map<String, Map<String, Long>> out = new LinkedHashMap<>();
        for (String rt : TABLES.keySet()) {
            try {
                out.put(rt, bucketsFor(rt, scope));
            } catch (Exception ex) {
                log.warn("bucketsFor({}) failed: {}", rt, ex.getMessage());
                Map<String, Long> empty = new LinkedHashMap<>();
                BUCKETS.forEach(b -> empty.put(b, 0L));
                out.put(rt, empty);
            }
        }
        return out;
    }

    /**
     * Returns true when scope == mine, false when scope == all.
     * "all" is for people whose permissions reach every department for this
     * record type (any of them when {@code type} is null); others get a 403.
     */
    private boolean resolveMineOnly(String scope, com.qms.common.enums.QmsRecordType type) {
        if (scope == null || "mine".equalsIgnoreCase(scope)) return true;
        if ("all".equalsIgnoreCase(scope)) {
            var me = access.me();
            boolean all = type != null ? me.seesAll(type)
                    : com.qms.module.qms.common.access.QmsAction.recordTypes().stream().anyMatch(me::seesAll);
            if (all) return false;
            throw AppException.forbidden("scope=all needs a QMS permission that covers every department.");
        }
        throw AppException.badRequest("Unknown scope: " + scope + " (mine|all)");
    }

    private Long currentUserId() {
        return orgSecurity.currentUser().map(User::getId)
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
    }
}
