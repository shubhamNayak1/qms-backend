package com.qms.module.qms.common.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.common.dto.BulkActionRequest;
import com.qms.module.qms.common.dto.BulkActionResult;
import com.qms.module.qms.common.service.QmsBulkActionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * Block #27 — single endpoint that runs a bulk action across the chosen
 * QMS record type. Action is in the body so one POST path can carry
 * CLOSE / CANCEL / REASSIGN; per-row results come back in the response
 * so the UI can show green and red rows in one dialog.
 */
@RestController
@RequestMapping("/api/v1/qms/{recordType}/bulk")
@RequiredArgsConstructor
@Tag(name = "QMS · bulk actions")
@SecurityRequirement(name = "bearerAuth")
public class QmsBulkActionController {

    private final QmsBulkActionService service;

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','DEPT_HEAD')")
    @Operation(summary = "Run a bulk CLOSE / CANCEL / REASSIGN against many records in one call")
    public ResponseEntity<ApiResponse<BulkActionResult>> run(
            @PathVariable String recordType,
            @RequestBody  BulkActionRequest req) {
        return ApiResponse.ok(service.run(recordType, req));
    }
}
