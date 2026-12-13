package com.qms.module.audit.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Phase 4 Stage 1E — Per-record audit tab.
 *
 * Single endpoint powering the "Audit trail" tab on every record
 * detail page. UI calls
 *   GET /api/v1/audit/record/{recordType}/{recordId}
 * and renders the result as a reverse-chronological list of
 * field-level changes.
 */
@RestController
@RequestMapping("/api/v1/audit")
@RequiredArgsConstructor
@Tag(name = "Audit · Record changes")
@SecurityRequirement(name = "bearerAuth")
public class RecordAuditController {

    private final RecordChangeLogService service;

    @GetMapping("/record/{recordType}/{recordId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Column-level audit trail for one record, newest first.")
    public ResponseEntity<ApiResponse<List<RecordChangeLog>>> listFor(@PathVariable String recordType,
                                                                      @PathVariable Long recordId) {
        return ApiResponse.ok(service.listFor(recordType, recordId));
    }

    @GetMapping("/record/{recordType}/{recordId}/page")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Page<RecordChangeLog>>> listForPaged(@PathVariable String recordType,
                                                                             @PathVariable Long recordId,
                                                                             @RequestParam(defaultValue = "0")   int page,
                                                                             @RequestParam(defaultValue = "100") int size) {
        return ApiResponse.ok(service.listFor(recordType, recordId, PageRequest.of(page, size)));
    }

    @GetMapping("/user/{userId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Page<RecordChangeLog>>> listForUser(@PathVariable Long userId,
                                                                            @RequestParam(defaultValue = "0")   int page,
                                                                            @RequestParam(defaultValue = "100") int size) {
        return ApiResponse.ok(service.listForUser(userId, PageRequest.of(page, size)));
    }
}
