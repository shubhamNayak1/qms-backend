package com.qms.module.admin.migration.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import com.qms.module.admin.migration.entity.MigrationJob;
import com.qms.module.admin.migration.entity.MigrationRow;
import com.qms.module.admin.migration.service.MigrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/migration")
@RequiredArgsConstructor
@Tag(name = "Admin · Data migration")
@SecurityRequirement(name = "bearerAuth")
@PartOf(Product.QMS)
public class MigrationController {

    private final MigrationService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<List<MigrationJob>>> list() { return ApiResponse.ok(service.list()); }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<MigrationJob>> get(@PathVariable Long id) { return ApiResponse.ok(service.get(id)); }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<MigrationJob>> create(@RequestBody MigrationJob req) {
        return ApiResponse.created("Migration job created", service.create(req));
    }

    @PostMapping(value = "/{id}/upload", consumes = "multipart/form-data")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Upload CSV; rows persisted + job → VALIDATED")
    public ResponseEntity<ApiResponse<MigrationJob>> upload(@PathVariable Long id,
                                                            @RequestParam("file") MultipartFile file) throws IOException {
        return ApiResponse.ok(service.uploadCsv(id, file.getInputStream()));
    }

    @PostMapping("/{id}/run")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Run import — per-row REQUIRES_NEW tx. Ends COMPLETED/PARTIAL/FAILED.")
    public ResponseEntity<ApiResponse<MigrationJob>> run(@PathVariable Long id) {
        return ApiResponse.ok(service.runImport(id));
    }

    @GetMapping("/{id}/rows")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<List<MigrationRow>>> rows(@PathVariable Long id) {
        return ApiResponse.ok(service.rows(id));
    }
}
