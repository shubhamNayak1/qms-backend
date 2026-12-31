package com.qms.module.security.dsar.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.security.dsar.entity.DsarRequest;
import com.qms.module.security.dsar.entity.DsarRequest.Status;
import com.qms.module.security.dsar.service.DsarService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/dsar")
@RequiredArgsConstructor
@Tag(name = "Admin · GDPR DSAR")
@SecurityRequirement(name = "bearerAuth")
public class DsarController {

    private final DsarService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or hasAuthority('DPO')")
    public ResponseEntity<ApiResponse<List<DsarRequest>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or hasAuthority('DPO')")
    public ResponseEntity<ApiResponse<DsarRequest>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or hasAuthority('DPO')")
    public ResponseEntity<ApiResponse<DsarRequest>> create(@RequestBody DsarRequest req) {
        return ApiResponse.created("DSAR request filed", service.create(req));
    }

    @PostMapping("/{id}/triage")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or hasAuthority('DPO')")
    public ResponseEntity<ApiResponse<DsarRequest>> triage(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body) {
        Long assigneeId = body.get("assigneeId") == null ? null
                : Long.valueOf(body.get("assigneeId").toString());
        Status next;
        try {
            next = Status.valueOf(body.getOrDefault("nextStatus", "OPEN").toString().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw AppException.badRequest("Invalid nextStatus.");
        }
        return ApiResponse.ok("Triaged", service.triage(id, assigneeId, next));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or hasAuthority('DPO')")
    public ResponseEntity<ApiResponse<DsarRequest>> reject(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        return ApiResponse.ok("Rejected", service.reject(id, body.get("decisionNotes")));
    }

    @PostMapping(value = "/{id}/fulfill-access", produces = "application/zip")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or hasAuthority('DPO')")
    @Operation(summary = "Build the subject-access ZIP, mark the request COMPLETED")
    public ResponseEntity<byte[]> fulfillAccess(@PathVariable Long id) {
        byte[] zip = service.fulfillAccess(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"dsar-" + id + ".zip\"")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(zip);
    }
}
