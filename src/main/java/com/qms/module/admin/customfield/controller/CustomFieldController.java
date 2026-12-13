package com.qms.module.admin.customfield.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.customfield.entity.CustomFieldDefinition;
import com.qms.module.admin.customfield.service.CustomFieldService;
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
 * Phase 4 Stage 1A — custom field admin endpoints.
 *
 * Definitions:
 *   GET    /definitions                      — all enabled + disabled
 *   GET    /definitions/{recordType}         — module view
 *   GET    /definitions/{recordType}/active  — read-only per-module
 *                                              list used by module
 *                                              detail pages to render
 *                                              the custom-field block
 *   POST   /definitions
 *   DELETE /definitions/{id}
 *
 * Values are set through the module's own write path (via
 * {@code CustomFieldService.save(recordType, recordId, map)}); this
 * controller exposes a read endpoint for inspection and a write for
 * out-of-band fixes.
 *
 * Writing arbitrary custom-field values is gated behind the module's
 * normal role check — admin at this controller level is only for
 * creating/editing the field catalog.
 */
@RestController
@RequestMapping("/api/v1/admin/custom-fields")
@RequiredArgsConstructor
@Tag(name = "Admin · Custom fields")
@SecurityRequirement(name = "bearerAuth")
public class CustomFieldController {

    private final CustomFieldService service;

    // ── Definitions ──

    @GetMapping("/definitions")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<CustomFieldDefinition>>> listAll() {
        return ApiResponse.ok(service.listAll());
    }

    @GetMapping("/definitions/{recordType}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<CustomFieldDefinition>>> listForType(@PathVariable String recordType) {
        return ApiResponse.ok(service.listFor(recordType));
    }

    @GetMapping("/definitions/{recordType}/active")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Active (enabled, not deleted) custom field definitions for one record type — used by module detail pages.")
    public ResponseEntity<ApiResponse<List<CustomFieldDefinition>>> listActiveForType(@PathVariable String recordType) {
        return ApiResponse.ok(service.activeFor(recordType));
    }

    @PostMapping("/definitions")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Create / update a custom field definition")
    public ResponseEntity<ApiResponse<CustomFieldDefinition>> save(@RequestBody CustomFieldDefinition req) {
        return ApiResponse.ok(service.saveDefinition(req));
    }

    @DeleteMapping("/definitions/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.deleteDefinition(id);
        return ApiResponse.noContent("Custom field removed");
    }

    // ── Values (per-record) ──

    @GetMapping("/values/{recordType}/{recordId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Map<String, String>>> load(@PathVariable String recordType,
                                                                   @PathVariable Long recordId) {
        return ApiResponse.ok(service.load(recordType, recordId));
    }

    @PostMapping("/values/{recordType}/{recordId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Out-of-band write for custom field values. Modules normally write via CustomFieldService.save() inside their own transaction.")
    public ResponseEntity<ApiResponse<Map<String, String>>> save(@PathVariable String recordType,
                                                                   @PathVariable Long recordId,
                                                                   @RequestBody Map<String, String> body) {
        return ApiResponse.ok(service.save(recordType, recordId, body));
    }
}
