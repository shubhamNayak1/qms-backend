package com.qms.module.reports.mgmtreview.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import com.qms.module.reports.mgmtreview.entity.ManagementReview;
import com.qms.module.reports.mgmtreview.service.ManagementReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * Phase 4 Stage 10B — Management Review endpoints.
 *
 * LIST + GET are open to any authenticated user; GENERATE + DELETE are
 * QA_HEAD / QA_MANAGER / SUPER_ADMIN only.
 */
@RestController
@RequestMapping("/api/v1/reports/management-review")
@RequiredArgsConstructor
@Tag(name = "Reports · Management Review")
@SecurityRequirement(name = "bearerAuth")
@PartOf(Product.QMS)
public class ManagementReviewController {

    private final ManagementReviewService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_HEAD','QA_MANAGER','SITE_HEAD') or hasAuthority('REPORT_VIEW')")
    public ResponseEntity<ApiResponse<List<ManagementReview>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_HEAD','QA_MANAGER','SITE_HEAD') or hasAuthority('REPORT_VIEW')")
    public ResponseEntity<ApiResponse<ManagementReview>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping("/generate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_HEAD','QA_MANAGER')")
    @Operation(summary = "Generate a Management Review KPI pack for the given window")
    public ResponseEntity<ApiResponse<ManagementReview>> generate(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "AD_HOC") ManagementReview.Kind kind) {
        return ApiResponse.ok(service.generate(from, to, kind));
    }

    @GetMapping("/{id}/download")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_HEAD','QA_MANAGER','SITE_HEAD') or hasAuthority('REPORT_VIEW')")
    public ResponseEntity<byte[]> download(@PathVariable Long id) {
        var row = service.get(id);
        byte[] body = service.downloadPdf(id);
        String filename = row.getReportNumber() + ".pdf";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(body);
    }

    /** Packs are never deleted. */
    @PatchMapping("/{id}/disable")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_HEAD','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> disable(@PathVariable Long id) {
        service.disable(id);
        return ApiResponse.ok("Management review disabled", null);
    }

    @PatchMapping("/{id}/enable")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_HEAD','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> enable(@PathVariable Long id) {
        service.enable(id);
        return ApiResponse.ok("Management review enabled", null);
    }
}
