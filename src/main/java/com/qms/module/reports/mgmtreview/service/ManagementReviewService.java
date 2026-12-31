package com.qms.module.reports.mgmtreview.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.reports.mgmtreview.entity.ManagementReview;
import com.qms.module.reports.mgmtreview.repository.ManagementReviewRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 10B — builds the Management Review KPI pack from the BI
 * materialized views + qms_risk.
 *
 * Aggregation runs over bi_qms_records so OOS/Recall/APR/Risk are all
 * included (Phase 4 Stage 10A), not just the five original QMS modules.
 * KPIs are serialised to a lightweight tab-separated summary string
 * stored in summary_json so the list page can render chips without
 * touching the PDF.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ManagementReviewService {

    private static final DateTimeFormatter RN_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    private final com.qms.module.qms.common.service.RecordNumberGenerator numbers;
    private final ManagementReviewRepository repo;
    private final JdbcTemplate jdbc;
    private final OrgSecurityService orgSecurity;
    private final com.qms.module.admin.pdftemplate.service.PdfTemplateService pdfTemplateService;
    @PersistenceContext
    private final EntityManager em;

    @Transactional(readOnly = true)
    public List<ManagementReview> list() {
        return repo.findAllByOrderByPeriodToDesc();     // disabled packs are listed too, marked "disabled"
    }

    /** Any pack, disabled or not: a disabled pack can still be viewed and downloaded. */
    @Transactional(readOnly = true)
    public ManagementReview get(Long id) {
        return repo.findById(id)
                .orElseThrow(() -> AppException.notFound("ManagementReview", id));
    }

    /**
     * Generate a new report for [from, to]. Returns the row (metadata
     * only); the PDF bytes are stored in the sibling blob table. kind is
     * MONTHLY for the standard calendar-month window, else AD_HOC.
     */
    @Transactional
    public ManagementReview generate(LocalDate from, LocalDate to, ManagementReview.Kind kind) {
        if (from == null || to == null || to.isBefore(from)) {
            throw AppException.badRequest("Review window is invalid.");
        }

        // Idempotency: if a MONTHLY row already exists for the exact same
        // window, return it instead of writing a duplicate. Manual re-runs
        // can use kind=AD_HOC to always create a new row.
        if (kind == ManagementReview.Kind.MONTHLY) {
            var existing = repo.findMonthlyForPeriod(from, to);
            if (existing.isPresent()) return existing.get();
        }

        Map<String, Object> kpis = aggregateKpis(from, to);

        String title = "Management Review — " + from + " to " + to;
        byte[] pdf = ManagementReviewPdf.render(title, from, to, kpis,
                pdfTemplateService.decorator("MANAGEMENT_REVIEW", title, null));

        var me = orgSecurity.currentUser().orElse(null);
        ManagementReview row = ManagementReview.builder()
                .reportNumber(nextReportNumber(to))
                .title(title)
                .periodFrom(from)
                .periodTo(to)
                .kind(kind == null ? ManagementReview.Kind.AD_HOC : kind)
                .summaryJson(toSummaryJson(kpis))
                .generatedAt(LocalDateTime.now(ZoneIds.app()))
                .generatedById(me == null ? null : me.getId())
                .generatedByName(me == null ? "system" : me.getFullName())
                .build();
        row = repo.save(row);

        // Save the PDF blob in its own row to keep the metadata table small.
        jdbc.update(
                "INSERT INTO qms_management_review_blob(review_id, body, size_bytes, mime_type) " +
                "VALUES (?, ?, ?, 'application/pdf')",
                row.getId(), pdf, pdf.length);

        row.setPdfRef("blob:" + row.getId());
        repo.save(row);
        return row;
    }

    /**
     * Returns the stored PDF for a given report id. Throws if either the
     * row or its blob is missing (soft-deleted or never attached).
     */
    @Transactional(readOnly = true)
    public byte[] downloadPdf(Long id) {
        ManagementReview row = get(id);
        Object body = jdbc.queryForObject(
                "SELECT body FROM qms_management_review_blob WHERE review_id = ?",
                new Object[]{ row.getId() }, byte[].class);
        if (!(body instanceof byte[] b) || b.length == 0) {
            throw AppException.notFound("ManagementReviewBlob", id);
        }
        return b;
    }

    /** Packs are never deleted: a disabled pack stays listed (and downloadable) and can be enabled again. */
    @com.qms.module.audit.annotation.Audited(action = com.qms.common.enums.AuditAction.DISABLE,
             module = com.qms.common.enums.AuditModule.REPORT,
             entityType = "ManagementReview", entityIdArgIndex = 0, captureNewValue = false,
             description = "Management review disabled")
    @Transactional
    public void disable(Long id) {
        ManagementReview row = get(id);
        row.setIsDeleted(true);
        repo.save(row);
    }

    @com.qms.module.audit.annotation.Audited(action = com.qms.common.enums.AuditAction.ENABLE,
             module = com.qms.common.enums.AuditModule.REPORT,
             entityType = "ManagementReview", entityIdArgIndex = 0, captureNewValue = false,
             description = "Management review enabled")
    @Transactional
    public void enable(Long id) {
        ManagementReview row = get(id);
        row.setIsDeleted(false);
        repo.save(row);
    }

    // ── KPI aggregation ──────────────────────

    @SuppressWarnings("unchecked")
    private Map<String, Object> aggregateKpis(LocalDate from, LocalDate to) {
        Map<String, Object> out = new LinkedHashMap<>();

        // Raised + closed counts over the window.
        List<Object[]> totals = em.createNativeQuery(
                "SELECT " +
                "  SUM(CASE WHEN CAST(created_at AS DATE) BETWEEN :from AND :to THEN 1 ELSE 0 END) AS raised, " +
                "  SUM(CASE WHEN closed_date      BETWEEN :from AND :to THEN 1 ELSE 0 END) AS closed, " +
                "  SUM(CASE WHEN CAST(created_at AS DATE) <= :to AND (closed_date IS NULL OR closed_date > :to) THEN 1 ELSE 0 END) AS still_open, " +
                "  AVG(CASE WHEN closed_date BETWEEN :from AND :to THEN days_open END) AS avg_close_days " +
                "FROM bi_qms_records")
                .setParameter("from", from).setParameter("to", to)
                .getResultList();
        Object[] t = totals.isEmpty() ? new Object[]{0, 0, 0, null} : totals.get(0);
        out.put("totalRaised", num(t[0]));
        out.put("totalClosed", num(t[1]));
        out.put("stillOpen",   num(t[2]));
        out.put("avgDaysToClose", t[3] == null ? 0 : ((Number) t[3]).doubleValue());

        // Per-module (raised | closed) rows.
        List<Object[]> perModule = em.createNativeQuery(
                "SELECT record_type, " +
                "  SUM(CASE WHEN CAST(created_at AS DATE) BETWEEN :from AND :to THEN 1 ELSE 0 END) AS raised, " +
                "  SUM(CASE WHEN closed_date      BETWEEN :from AND :to THEN 1 ELSE 0 END) AS closed " +
                "FROM bi_qms_records " +
                "GROUP BY record_type " +
                "ORDER BY raised DESC NULLS LAST, record_type")
                .setParameter("from", from).setParameter("to", to)
                .getResultList();
        List<Object[]> perModuleClean = new ArrayList<>();
        for (Object[] row : perModule) {
            perModuleClean.add(new Object[]{ row[0], num(row[1]), num(row[2]) });
        }
        out.put("perModule", perModuleClean);

        // Open high-risk items from qms_risk — register snapshot at time of run.
        Number openHigh = (Number) em.createNativeQuery(
                "SELECT COUNT(*) FROM qms_risk " +
                "WHERE is_deleted = FALSE AND status <> 'CLOSED' " +
                "  AND risk_level IN ('HIGH','CRITICAL')")
                .getSingleResult();
        out.put("openHighRisk", openHigh == null ? 0 : openHigh.intValue());

        // Risk posture breakdown.
        List<Object[]> riskPosture = em.createNativeQuery(
                "SELECT risk_level, CAST(COUNT(*) AS INTEGER) AS n, CAST(AVG(rpn) AS NUMERIC(10,2)) AS avg_rpn " +
                "FROM qms_risk " +
                "WHERE is_deleted = FALSE AND status <> 'CLOSED' " +
                "GROUP BY risk_level " +
                "ORDER BY CASE risk_level " +
                "    WHEN 'CRITICAL' THEN 1 WHEN 'HIGH' THEN 2 " +
                "    WHEN 'MEDIUM' THEN 3 WHEN 'LOW' THEN 4 ELSE 5 END")
                .getResultList();
        out.put("riskPosture", riskPosture);

        // Oldest 10 items still open at period end.
        List<Object[]> oldestOpen = em.createNativeQuery(
                "SELECT record_type, record_number, title, status, ROUND(CAST(days_open AS NUMERIC)) AS days " +
                "FROM bi_qms_records " +
                "WHERE CAST(created_at AS DATE) <= :to " +
                "  AND (closed_date IS NULL OR closed_date > :to) " +
                "ORDER BY days_open DESC NULLS LAST " +
                "LIMIT 10")
                .setParameter("to", to)
                .getResultList();
        out.put("oldestOpen", oldestOpen);

        return out;
    }

    private static int num(Object v) {
        return v == null ? 0 : ((Number) v).intValue();
    }

    /**
     * Terse tab-separated summary so the list page's cards can render
     * KPI chips without parsing JSON. Kept intentionally forgiving of
     * missing keys so a future KPI drop-in doesn't break the list page.
     */
    private String toSummaryJson(Map<String, Object> kpis) {
        StringBuilder sb = new StringBuilder();
        sb.append("raised=").append(kpis.get("totalRaised")).append("\t");
        sb.append("closed=").append(kpis.get("totalClosed")).append("\t");
        sb.append("openEnd=").append(kpis.get("stillOpen")).append("\t");
        Object avg = kpis.get("avgDaysToClose");
        sb.append("avgDays=").append(avg instanceof Number n ? String.format("%.1f", n.doubleValue()) : "0");
        sb.append("\thighRisk=").append(kpis.get("openHighRisk"));
        return sb.toString();
    }

    private String nextReportNumber(LocalDate to) {
        String prefix = "MR-" + RN_FMT.format(to) + "-";
        numbers.oneAtATime("mgmt-review");
        long seq = repo.countByReportNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }

    /**
     * Convenience for the scheduler: the previous calendar month in the
     * app timezone. Window is inclusive of both ends.
     */
    public static LocalDate[] previousMonthWindow() {
        YearMonth prev = YearMonth.now(ZoneIds.app()).minusMonths(1);
        return new LocalDate[]{ prev.atDay(1), prev.atEndOfMonth() };
    }
}
