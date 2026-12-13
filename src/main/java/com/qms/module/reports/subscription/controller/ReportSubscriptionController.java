package com.qms.module.reports.subscription.controller;

import com.qms.common.response.ApiResponse;
import com.qms.common.util.ZoneIds;
import com.qms.module.reports.subscription.entity.ReportSubscription;
import com.qms.module.reports.subscription.entity.ReportSubscriptionRun;
import com.qms.module.reports.subscription.service.ReportSubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 4 Stage 10D — endpoints for a user's own report subscriptions.
 *
 * All endpoints are isAuthenticated (the service enforces owner-or-admin).
 * Each user manages their own list; SUPER_ADMIN can read/edit any row.
 */
@RestController
@RequestMapping("/api/v1/reports/subscriptions")
@RequiredArgsConstructor
@Tag(name = "Reports · Subscriptions")
@SecurityRequirement(name = "bearerAuth")
public class ReportSubscriptionController {

    private final ReportSubscriptionService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<ReportSubscription>>> listMine() {
        return ApiResponse.ok(service.listMine());
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ReportSubscription>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Create or update a subscription (id in body for updates)")
    public ResponseEntity<ApiResponse<ReportSubscription>> save(@RequestBody ReportSubscription req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }

    @PostMapping("/{id}/run-now")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Fire this subscription immediately (ignores next_due_at)")
    public ResponseEntity<ApiResponse<Void>> runNow(@PathVariable Long id) {
        service.get(id); // owner guard
        service.runOne(id, LocalDateTime.now(ZoneIds.app()));
        return ApiResponse.ok(null);
    }

    @GetMapping("/{id}/runs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<ReportSubscriptionRun>>> runs(@PathVariable Long id) {
        return ApiResponse.ok(service.listRuns(id));
    }

    @GetMapping("/runs/{runId}/download")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> download(@PathVariable Long runId) {
        ReportSubscriptionRun run = service.downloadRun(runId);
        String mime = run.getMimeType() == null ? "application/octet-stream" : run.getMimeType();
        String filename = "report-" + run.getId() + "." + extFor(mime);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType(mime))
                .body(run.getBody());
    }

    private static String extFor(String mime) {
        if (mime.contains("pdf")) return "pdf";
        if (mime.contains("spreadsheetml")) return "xlsx";
        if (mime.contains("csv")) return "csv";
        return "bin";
    }
}
