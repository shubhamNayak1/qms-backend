package com.qms.module.admin.erp.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.erp.adapter.ErpAdapter;
import com.qms.module.admin.erp.entity.ErpConnector;
import com.qms.module.admin.erp.service.ErpConnectorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

/**
 * Phase 4 Stage 9H — Admin ERP connector surface.
 *
 *   GET    /api/v1/admin/erp-connectors         — list
 *   POST   /api/v1/admin/erp-connectors         — upsert by code
 *   DELETE /api/v1/admin/erp-connectors/{id}    — soft delete (SUPER_ADMIN)
 *   POST   /api/v1/admin/erp-connectors/{id}/ping           — test connectivity
 *   GET    /api/v1/admin/erp-connectors/{id}/material/{code} — material lookup
 *   GET    /api/v1/admin/erp-connectors/{id}/batch/{batchId} — batch lookup
 */
@RestController
@RequestMapping("/api/v1/admin/erp-connectors")
@RequiredArgsConstructor
@Tag(name = "Admin · ERP connectors")
@SecurityRequirement(name = "bearerAuth")
public class ErpConnectorController {

    private final ErpConnectorService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<List<ErpConnector>>> listAll() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Upsert by code. credentialRef stays a REFERENCE only — the "
                       + "actual secret lives in the Render env, never in the DB.")
    public ResponseEntity<ApiResponse<ErpConnector>> save(@RequestBody ErpConnector req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.softDelete(id);
        return ApiResponse.noContent("Connector removed");
    }

    @PostMapping("/{id}/ping")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','QA_HEAD')")
    @Operation(summary = "Round-trip a lightweight call to the configured ERP endpoint and "
                       + "stamp lastPing* on the row.")
    public ResponseEntity<ApiResponse<ErpConnector>> ping(@PathVariable Long id) {
        return ApiResponse.ok(service.ping(id));
    }

    @GetMapping("/{id}/material/{code}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Optional<ErpAdapter.MaterialRecord>>> material(
            @PathVariable Long id, @PathVariable String code) {
        return ApiResponse.ok(service.fetchMaterial(id, code));
    }

    @GetMapping("/{id}/batch/{batchId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Optional<ErpAdapter.BatchRecord>>> batch(
            @PathVariable Long id, @PathVariable String batchId) {
        return ApiResponse.ok(service.fetchBatch(id, batchId));
    }
}
