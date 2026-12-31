package com.qms.module.qmsaudit.controller;

import com.qms.common.product.ClientStaffOnly;
import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import com.qms.module.qmsaudit.entity.AuditFinding;
import com.qms.module.qmsaudit.service.AuditFindingService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/qms-audits")
@RequiredArgsConstructor
@Tag(name = "QMS Audits · Findings")
@SecurityRequirement(name = "bearerAuth")
public class AuditFindingController {

    private static final String AUDITORS = "hasAnyRole('SUPER_ADMIN','QA_MANAGER','AUDITOR') or @orgSecurity.isCurrentUserQaHead()";

    private final AuditFindingService service;

    public record Note(String text) {}

    @GetMapping("/{auditId}/findings")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','AUDITOR','QA_ENGINEER') or @orgSecurity.isCurrentUserQaHead() or hasAuthority('AUDIT_VIEW')")
    public ResponseEntity<ApiResponse<List<AuditFinding>>> list(@PathVariable Long auditId) {
        return ApiResponse.ok(service.of(auditId));
    }

    @PostMapping("/{auditId}/findings")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<AuditFinding>> add(@PathVariable Long auditId, @Valid @RequestBody AuditFindingService.Entry entry) {
        return ApiResponse.created("Finding recorded", service.add(auditId, entry));
    }

    @PutMapping("/findings/{id}")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<AuditFinding>> change(@PathVariable Long id, @Valid @RequestBody AuditFindingService.Entry entry) {
        return ApiResponse.ok("Finding changed", service.change(id, entry));
    }

    @PostMapping("/findings/{id}/close")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<AuditFinding>> close(@PathVariable Long id, @RequestBody Note note) {
        return ApiResponse.ok("Finding closed", service.close(id, note.text()));
    }

    @PostMapping("/findings/{id}/void")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<AuditFinding>> withdraw(@PathVariable Long id, @RequestBody Note note) {
        return ApiResponse.ok("Finding withdrawn", service.withdraw(id, note.text()));
    }

    @PostMapping("/findings/{id}/capa")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    @PartOf(Product.QMS)
    public ResponseEntity<ApiResponse<AuditFinding>> raiseCapa(@PathVariable Long id) {
        return ApiResponse.ok("CAPA raised", service.raiseCapa(id));
    }
}
