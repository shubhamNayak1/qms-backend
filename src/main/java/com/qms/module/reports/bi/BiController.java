package com.qms.module.reports.bi;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Phase 3 Block #14 — thin BI endpoints.
 *
 * Point Metabase / Superset at the materialized views directly. These
 * endpoints exist for the in-app dashboard and for an on-demand
 * refresh when SUPER_ADMIN clicks "Refresh BI".
 */
@RestController
@RequestMapping("/api/v1/reports/bi")
@RequiredArgsConstructor
@Tag(name = "Reports · BI")
@SecurityRequirement(name = "bearerAuth")
@PartOf(Product.QMS)
public class BiController {

    @PersistenceContext
    private final EntityManager em;
    private final BiRefreshRunner refresher;

    @PostMapping("/refresh")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "On-demand refresh of the BI materialized views")
    public ResponseEntity<ApiResponse<Map<String, String>>> refresh() {
        refresher.refresh();
        return ApiResponse.ok(Map.of("status", "refreshed"));
    }

    @GetMapping("/monthly")
    @PreAuthorize("@qmsAccess.seesAny() or hasAuthority('REPORT_VIEW')")
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse<List<Object[]>>> monthly() {
        List<Object[]> rows = em.createNativeQuery(
                "SELECT record_type, month, status, site_id, n, avg_days_open " +
                "FROM bi_qms_monthly ORDER BY month DESC, record_type, status").getResultList();
        return ApiResponse.ok(rows);
    }

    @GetMapping("/dept-load")
    @PreAuthorize("@qmsAccess.seesAny() or hasAuthority('REPORT_VIEW')")
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse<List<Object[]>>> deptLoad() {
        List<Object[]> rows = em.createNativeQuery(
                "SELECT department_id, record_type, open_count, p95_days_open, avg_days_open " +
                "FROM bi_qms_dept_load ORDER BY department_id, record_type").getResultList();
        return ApiResponse.ok(rows);
    }

    /**
     * Phase 4 Stage 10C — longitudinal risk trending. One row per
     * (month, risk_level) across open risks. The FE draws a stacked-area
     * chart from this to show how the register's risk-level mix shifts
     * over time (goal: shrinking HIGH/CRITICAL area month over month).
     */
    @GetMapping("/risk-trending")
    @PreAuthorize("@qmsAccess.seesAny() or hasAuthority('REPORT_VIEW')")
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public ResponseEntity<ApiResponse<List<Object[]>>> riskTrending() {
        List<Object[]> rows = em.createNativeQuery(
                "SELECT month, risk_level, n, avg_rpn, max_rpn " +
                "FROM bi_risk_trending ORDER BY month DESC, " +
                "CASE risk_level WHEN 'CRITICAL' THEN 1 WHEN 'HIGH' THEN 2 " +
                "                WHEN 'MEDIUM' THEN 3 WHEN 'LOW' THEN 4 ELSE 5 END"
        ).getResultList();
        return ApiResponse.ok(rows);
    }
}
