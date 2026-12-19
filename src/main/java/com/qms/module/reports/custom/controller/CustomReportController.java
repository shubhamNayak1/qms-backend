package com.qms.module.reports.custom.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.reports.custom.dto.*;
import com.qms.module.reports.custom.service.CustomReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 11 — custom report builder endpoints.
 *
 * All endpoints require MOD_REPORTS (handled at the Spring-Security level).
 * Per-row visibility + edit rights live in CustomReportService.
 */
@RestController
@RequestMapping("/api/v1/reports/custom")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class CustomReportController {

    private final CustomReportService service;

    @GetMapping("/fields")
    public ResponseEntity<ApiResponse<CustomReportFieldsResponse>> fields() {
        return ApiResponse.ok(service.fieldCatalog());
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<CustomReportDto>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<CustomReportDto>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<CustomReportDto>> create(@Valid @RequestBody SaveCustomReportRequest req) {
        return ApiResponse.created("Custom report created", service.save(null, req));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<CustomReportDto>> update(@PathVariable Long id,
                                                                @Valid @RequestBody SaveCustomReportRequest req) {
        return ApiResponse.ok(service.save(id, req));
    }

    /** Reports are never deleted. */
    @PatchMapping("/{id}/disable")
    public ResponseEntity<ApiResponse<Void>> disable(@PathVariable Long id) {
        service.setDisabled(id, true);
        return ApiResponse.ok("Report disabled", null);
    }

    @PatchMapping("/{id}/enable")
    public ResponseEntity<ApiResponse<Void>> enable(@PathVariable Long id) {
        service.setDisabled(id, false);
        return ApiResponse.ok("Report enabled", null);
    }

    /** Live preview — does NOT persist the report; used by the builder page. */
    @PostMapping("/preview")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> preview(
            @RequestBody SavedReportSpec spec,
            @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.preview(spec, limit));
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long id,
                                           @RequestParam(defaultValue = "XLSX") String format) {
        CustomReportService.Format fmt;
        try {
            fmt = CustomReportService.Format.valueOf(format.toUpperCase());
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().build();
        }
        CustomReportService.Rendered r = service.run(id, fmt);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(r.filename()).build().toString())
                .contentType(MediaType.parseMediaType(r.mime()))
                .contentLength(r.bytes().length)
                .body(r.bytes());
    }
}
