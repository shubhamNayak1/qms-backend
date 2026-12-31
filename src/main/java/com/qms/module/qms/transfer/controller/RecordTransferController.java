package com.qms.module.qms.transfer.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.qms.transfer.entity.RecordTransfer;
import com.qms.module.qms.transfer.service.RecordTransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/record-transfer")
@RequiredArgsConstructor
@Tag(name = "Admin · Transfer Records")
@SecurityRequirement(name = "bearerAuth")
public class RecordTransferController {

    private final RecordTransferService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<RecordTransfer>>> recent() {
        return ApiResponse.ok(service.listRecent());
    }

    @GetMapping("/for-user/{fromUserId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<RecordTransfer>>> forUser(
            @PathVariable Long fromUserId) {
        return ApiResponse.ok(service.listForFromUser(fromUserId));
    }

    @GetMapping("/preview")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "Count non-terminal records that would move")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> preview(
            @RequestParam Long fromUserId,
            @RequestParam(defaultValue = "ALL") String scope) {
        return ApiResponse.ok(service.preview(fromUserId, scope));
    }

    @PostMapping("/execute")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Reassign a user's in-flight records to another user")
    public ResponseEntity<ApiResponse<RecordTransfer>> execute(
            @RequestBody Map<String, Object> body) {
        Long fromId = numAs(body.get("fromUserId"));
        Long toId   = numAs(body.get("toUserId"));
        if (fromId == null || toId == null) {
            throw AppException.badRequest("fromUserId and toUserId are required.");
        }
        String scope  = (String) body.getOrDefault("scope",  "ALL");
        String reason = (String) body.getOrDefault("reason", null);
        return ApiResponse.created("Transfer executed",
                service.execute(fromId, toId, scope, reason));
    }

    /**
     * Phase 4 Stage 7J — per-record lines for one transfer. Admin
     * expands a row in the Transfer-Records history to see every
     * record that moved along with its before/after assignee.
     */
    @GetMapping("/{transferId}/lines")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "List all per-record lines written by this transfer")
    public ResponseEntity<ApiResponse<List<com.qms.module.qms.transfer.entity.RecordTransferLine>>> lines(
            @PathVariable Long transferId) {
        return ApiResponse.ok(service.linesFor(transferId));
    }

    /**
     * Phase 4 Stage 7J — history of transfers that touched one record.
     */
    @GetMapping("/record-history")
    @PreAuthorize("@qmsRecordGate.mayOpen(#recordType, #recordId)")
    @Operation(summary = "List transfer lines that touched a specific record")
    public ResponseEntity<ApiResponse<List<com.qms.module.qms.transfer.entity.RecordTransferLine>>> recordHistory(
            @RequestParam String recordType,
            @RequestParam Long   recordId) {
        return ApiResponse.ok(service.linesForRecord(recordType, recordId));
    }

    private Long numAs(Object v) {
        if (v == null)             return null;
        if (v instanceof Number n) return n.longValue();
        if (v instanceof String s && !s.isBlank()) return Long.valueOf(s.trim());
        return null;
    }
}
