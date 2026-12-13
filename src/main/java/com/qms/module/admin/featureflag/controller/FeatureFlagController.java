package com.qms.module.admin.featureflag.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.featureflag.entity.FeatureFlag;
import com.qms.module.admin.featureflag.entity.FeatureFlagChange;
import com.qms.module.admin.featureflag.service.FeatureFlagService;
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
@RequestMapping("/api/v1/admin/feature-flags")
@RequiredArgsConstructor
@Tag(name = "Admin · Feature flags")
@SecurityRequirement(name = "bearerAuth")
public class FeatureFlagController {

    private final FeatureFlagService service;

    public record FlagChangeRequest(FeatureFlag flag, String reason) {}
    public record DeleteRequest(String reason) {}

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<FeatureFlag>>> listAll() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Create / update a feature flag; every write is captured in the audit trail")
    public ResponseEntity<ApiResponse<FeatureFlag>> save(@RequestBody FlagChangeRequest req) {
        return ApiResponse.ok(service.save(req.flag(), req.reason()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id, @RequestBody(required = false) DeleteRequest req) {
        service.delete(id, req == null ? null : req.reason());
        return ApiResponse.noContent("Flag removed");
    }

    @GetMapping("/{id}/audit")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<FeatureFlagChange>>> audit(@PathVariable Long id) {
        return ApiResponse.ok(service.auditTrail(id));
    }

    @GetMapping("/evaluate/{flagKey}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Evaluate one flag for the calling user")
    public ResponseEntity<ApiResponse<Boolean>> evaluate(@PathVariable String flagKey) {
        return ApiResponse.ok(service.isOn(flagKey));
    }

    @GetMapping("/bootstrap")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Map of every flag → evaluated boolean for the calling user. UI calls this on login.")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> bootstrap() {
        return ApiResponse.ok(service.bootstrap());
    }
}
