package com.qms.module.security.retention.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import com.qms.module.security.retention.entity.RetentionActionLog;
import com.qms.module.security.retention.entity.RetentionPolicy;
import com.qms.module.security.retention.service.RetentionPolicyService;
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
@RequestMapping("/api/v1/admin/retention")
@RequiredArgsConstructor
@Tag(name = "Admin · Retention Policy")
@SecurityRequirement(name = "bearerAuth")
@PartOf(Product.QMS)
public class RetentionPolicyController {

    private final RetentionPolicyService service;

    @GetMapping("/policies")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<RetentionPolicy>>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping("/policies")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<RetentionPolicy>> save(@RequestBody RetentionPolicy req) {
        return ApiResponse.ok("Saved", service.save(req));
    }

    @GetMapping("/log")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<RetentionActionLog>>> recentLog() {
        return ApiResponse.ok(service.recentLog());
    }

    @PostMapping("/run-now")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Trigger the retention sweep immediately (archives matching records; nothing is deleted)")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> runNow() {
        return ApiResponse.ok("Sweep complete", service.runSweep());
    }
}
