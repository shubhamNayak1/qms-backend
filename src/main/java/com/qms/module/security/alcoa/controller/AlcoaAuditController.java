package com.qms.module.security.alcoa.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import com.qms.module.security.alcoa.entity.AlcoaAuditFinding;
import com.qms.module.security.alcoa.entity.AlcoaAuditRun;
import com.qms.module.security.alcoa.service.AlcoaAuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/alcoa")
@RequiredArgsConstructor
@Tag(name = "Admin · ALCOA+ Self-Audit")
@SecurityRequirement(name = "bearerAuth")
@PartOf(Product.QMS)
public class AlcoaAuditController {

    private final AlcoaAuditService service;

    @GetMapping("/runs")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<AlcoaAuditRun>>> listRuns() {
        return ApiResponse.ok(service.listRuns());
    }

    @GetMapping("/runs/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<AlcoaAuditRun>> getRun(@PathVariable Long id) {
        return ApiResponse.ok(service.getRun(id));
    }

    @GetMapping("/runs/{id}/findings")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<AlcoaAuditFinding>>> findingsFor(@PathVariable Long id) {
        return ApiResponse.ok(service.findingsFor(id));
    }

    @PostMapping("/run-now")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "Trigger an ALCOA+ self-audit run immediately")
    public ResponseEntity<ApiResponse<AlcoaAuditRun>> runNow() {
        return ApiResponse.ok("Run complete", service.runNow());
    }
}
