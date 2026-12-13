package com.qms.module.qms.qrm.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.qrm.entity.Risk;
import com.qms.module.qms.qrm.entity.RiskControl;
import com.qms.module.qms.qrm.entity.RiskReview;
import com.qms.module.qms.qrm.service.RiskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Phase 3 Block #3 — QRM endpoints.
 *   GET    /qms/risks
 *   POST   /qms/risks                  create/update
 *   GET    /qms/risks/{id}
 *   DELETE /qms/risks/{id}
 *   GET    /qms/risks/{id}/controls
 *   POST   /qms/risks/{id}/controls    create/update
 *   GET    /qms/risks/{id}/reviews
 *   POST   /qms/risks/{id}/reviews     stamp a periodic review
 */
@RestController
@RequestMapping("/api/v1/qms/risks")
@RequiredArgsConstructor
@Tag(name = "QMS · QRM (Quality Risk Management)")
@SecurityRequirement(name = "bearerAuth")
public class RiskController {

    private final RiskService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Risk>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Risk>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','DEPT_HEAD')")
    @Operation(summary = "Create or update a risk row (id in body for updates)")
    public ResponseEntity<ApiResponse<Risk>> save(@RequestBody Risk req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.noContent("Risk removed");
    }

    /**
     * Phase 4 Stage 10F — derived closure status so the UI can show the
     * real waiter instead of a blanket "pending from QA".
     */
    @GetMapping("/{id}/closure-status")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> closureStatus(@PathVariable Long id) {
        return ApiResponse.ok(service.closureStatus(id));
    }

    // ── Controls ──

    @GetMapping("/{id}/controls")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<RiskControl>>> controls(@PathVariable Long id) {
        return ApiResponse.ok(service.controls(id));
    }

    @PostMapping("/{id}/controls")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','DEPT_HEAD')")
    public ResponseEntity<ApiResponse<RiskControl>> saveControl(
            @PathVariable("id") Long riskId, @RequestBody RiskControl req) {
        return ApiResponse.ok(service.saveControl(riskId, req));
    }

    // ── Reviews ──

    @GetMapping("/{id}/reviews")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<RiskReview>>> reviews(@PathVariable Long id) {
        return ApiResponse.ok(service.reviews(id));
    }

    @PostMapping("/{id}/reviews")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Stamp a periodic review on a risk")
    public ResponseEntity<ApiResponse<RiskReview>> postReview(
            @PathVariable("id") Long riskId, @RequestBody RiskReview req) {
        return ApiResponse.ok(service.postReview(riskId, req));
    }
}
