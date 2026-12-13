package com.qms.module.admin.fieldvisibility.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.fieldvisibility.entity.FieldVisibility;
import com.qms.module.admin.fieldvisibility.service.FieldVisibilityService;
import com.qms.module.admin.fieldvisibility.service.FieldVisibilityService.FieldRule;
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
@RequestMapping("/api/v1/admin/field-visibility")
@RequiredArgsConstructor
@Tag(name = "Admin · Field visibility")
@SecurityRequirement(name = "bearerAuth")
public class FieldVisibilityController {

    private final FieldVisibilityService service;

    @GetMapping("/{recordType}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<FieldVisibility>>> list(@PathVariable String recordType) {
        return ApiResponse.ok(service.listAll(recordType));
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<FieldVisibility>> save(@RequestBody FieldVisibility req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.noContent("Rule removed");
    }

    @GetMapping("/{recordType}/for-me")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Resolved field rules for the current user — UI pulls this per record-type to gate render + submit.")
    public ResponseEntity<ApiResponse<Map<String, FieldRule>>> forMe(@PathVariable String recordType) {
        return ApiResponse.ok(service.rulesForCurrentUser(recordType));
    }
}
