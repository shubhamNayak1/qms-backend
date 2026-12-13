package com.qms.module.reports.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.reports.entity.ScheduledReport;
import com.qms.module.reports.entity.ScheduledReportRun;
import com.qms.module.reports.service.ScheduledReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Block #21 — CRUD for user-configured scheduled reports + read access to
 * their run history. QA_MANAGER + SUPER_ADMIN can schedule; anyone can view.
 */
@RestController
@RequestMapping("/api/v1/reports/scheduled")
@RequiredArgsConstructor
@Tag(name = "Scheduled reports")
@SecurityRequirement(name = "bearerAuth")
public class ScheduledReportController {

    private final ScheduledReportService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<ScheduledReport>>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Create or update a scheduled report (id optional)")
    public ResponseEntity<ApiResponse<ScheduledReport>> save(@RequestBody ScheduledReport body) {
        return ApiResponse.ok(service.save(body));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.noContent("Schedule removed");
    }

    @GetMapping("/{id}/runs")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Last 50 run history rows for a schedule (newest first)")
    public ResponseEntity<ApiResponse<List<ScheduledReportRun>>> runs(@PathVariable Long id) {
        return ApiResponse.ok(service.runs(id));
    }
}
