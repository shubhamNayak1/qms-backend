package com.qms.module.admin.fieldhelp.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.fieldhelp.entity.FieldHelp;
import com.qms.module.admin.fieldhelp.service.FieldHelpService;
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
 * Phase 4 Stage 9F — Admin-editable field help text.
 *
 * Admin surface (gated):
 *   GET    /api/v1/admin/field-help         — list every row
 *   POST   /api/v1/admin/field-help         — upsert by (module, fieldKey)
 *   DELETE /api/v1/admin/field-help/{id}    — soft delete
 *
 * UI surface (any authenticated user):
 *   GET /api/v1/field-help/{module}         — { fieldKey -> helpText }
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Admin · Field help")
@SecurityRequirement(name = "bearerAuth")
public class FieldHelpController {

    private final FieldHelpService service;

    // ── Admin ──
    @GetMapping("/api/v1/admin/field-help")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','QA_HEAD')")
    public ResponseEntity<ApiResponse<List<FieldHelp>>> listAll() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping("/api/v1/admin/field-help")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','QA_HEAD')")
    @Operation(summary = "Upsert by (module, fieldKey).")
    public ResponseEntity<ApiResponse<FieldHelp>> save(@RequestBody FieldHelp req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/api/v1/admin/field-help/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.softDelete(id);
        return ApiResponse.noContent("Field help removed");
    }

    // ── Public read ──
    @GetMapping("/api/v1/field-help/{module}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Returns { fieldKey → helpText } for a module; UI caches in memory per page load.")
    public ResponseEntity<ApiResponse<Map<String, String>>> forModule(@PathVariable String module) {
        return ApiResponse.ok(service.helpFor(module.toUpperCase()));
    }
}
