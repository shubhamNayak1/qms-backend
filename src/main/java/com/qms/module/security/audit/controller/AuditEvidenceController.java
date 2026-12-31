package com.qms.module.security.audit.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.audit.service.AuditEvidenceService;
import com.qms.module.user.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/audit/evidence")
@RequiredArgsConstructor
@Tag(name = "Audit · Inspector Evidence Bundle")
@SecurityRequirement(name = "bearerAuth")
@PartOf(Product.QMS)
public class AuditEvidenceController {

    private final AuditEvidenceService service;
    private final OrgSecurityService   orgSecurity;

    @GetMapping(value = "/{recordType}/{recordId}", produces = "application/zip")
    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('QA_MANAGER') or hasAuthority('AUDIT_EXPORT')")
    @Operation(summary = "Build + download the inspector evidence ZIP for a single QMS record")
    public ResponseEntity<byte[]> bundle(
            @PathVariable String recordType,
            @PathVariable Long   recordId) {
        String requestedBy = orgSecurity.currentUser().map(User::getUsername).orElse("SYSTEM");
        byte[] zip = service.build(recordType, recordId, requestedBy);
        String fname = "evidence-" + recordType + "-" + recordId + ".zip";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(zip);
    }
}
