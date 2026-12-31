package com.qms.module.qms.apr.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.apr.entity.Apr;
import com.qms.module.qms.apr.service.AprService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Phase 3 Block #4 — APR / PQR endpoints.
 *
 *   GET    /qms/apr?product=        list (optional product filter)
 *   POST   /qms/apr                 create DRAFT
 *   GET    /qms/apr/{id}
 *   POST   /qms/apr/{id}/generate   aggregate counts, DRAFT → GENERATED
 *   POST   /qms/apr/{id}/submit     GENERATED → UNDER_REVIEW
 *   POST   /qms/apr/{id}/decide     UNDER_REVIEW → APPROVED or REJECTED
 *   POST   /qms/apr/{id}/close      APPROVED → CLOSED
 */
@RestController
@RequestMapping("/api/v1/qms/apr")
@RequiredArgsConstructor
@Tag(name = "QMS · APR (Annual Product Review)")
@SecurityRequirement(name = "bearerAuth")
public class AprController {

    private final AprService service;

    @GetMapping
    @PreAuthorize("@qmsAccess.seesAny()")
    public ResponseEntity<ApiResponse<List<Apr>>> list(@RequestParam(required = false) String product) {
        return ApiResponse.ok(service.list(product));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@qmsAccess.seesAny()")
    public ResponseEntity<ApiResponse<Apr>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','DEPT_HEAD')")
    @Operation(summary = "Create a DRAFT APR for a (product, period) window")
    public ResponseEntity<ApiResponse<Apr>> create(@RequestBody Apr req) {
        return ApiResponse.created("APR created", service.create(req));
    }

    @PostMapping("/{id}/generate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Aggregate counts for the window and flip to GENERATED")
    public ResponseEntity<ApiResponse<Apr>> generate(@PathVariable Long id) {
        return ApiResponse.ok(service.generate(id));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Apr>> submit(@PathVariable Long id) {
        return ApiResponse.ok(service.submitForReview(id));
    }

    @PostMapping("/{id}/decide")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Approve or reject the APR; body = { decision: APPROVE|REJECT, comment: … }")
    public ResponseEntity<ApiResponse<Apr>> decide(
            @PathVariable Long id, @RequestBody Map<String, String> body) {
        return ApiResponse.ok(service.approve(id, body.get("decision"), body.get("comment")));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Apr>> close(@PathVariable Long id) {
        return ApiResponse.ok(service.close(id));
    }
}
