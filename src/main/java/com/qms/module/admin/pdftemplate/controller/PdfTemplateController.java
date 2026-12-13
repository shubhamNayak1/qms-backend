package com.qms.module.admin.pdftemplate.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Phase 4 Stage 9G — Admin PDF template editor.
 *
 *   GET    /api/v1/admin/pdf-templates        — list all rows
 *   GET    /api/v1/admin/pdf-templates/{module} — resolve (with fallback)
 *   POST   /api/v1/admin/pdf-templates        — upsert by module
 *   DELETE /api/v1/admin/pdf-templates/{id}   — soft delete
 */
@RestController
@RequestMapping("/api/v1/admin/pdf-templates")
@RequiredArgsConstructor
@Tag(name = "Admin · PDF templates")
@SecurityRequirement(name = "bearerAuth")
public class PdfTemplateController {

    private final PdfTemplateService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','QA_HEAD')")
    public ResponseEntity<ApiResponse<List<PdfTemplate>>> listAll() {
        return ApiResponse.ok(service.listAll());
    }

    @GetMapping("/{module}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<PdfTemplate>> resolve(@PathVariable String module) {
        return ApiResponse.ok(service.resolve(module));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','QA_HEAD')")
    public ResponseEntity<ApiResponse<PdfTemplate>> save(@RequestBody PdfTemplate req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.softDelete(id);
        return ApiResponse.noContent("PDF template removed");
    }
}
