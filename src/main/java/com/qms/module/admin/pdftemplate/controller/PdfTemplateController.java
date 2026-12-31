package com.qms.module.admin.pdftemplate.controller;

import com.qms.common.product.Products;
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
 */
@RestController
@RequestMapping("/api/v1/admin/pdf-templates")
@RequiredArgsConstructor
@Tag(name = "Admin · PDF templates")
@SecurityRequirement(name = "bearerAuth")
public class PdfTemplateController {

    private final PdfTemplateService service;
    private final Products products;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER','QA_HEAD')")
    public ResponseEntity<ApiResponse<List<PdfTemplate>>> listAll() {
        return ApiResponse.ok(service.listAll().stream().filter(t -> products.hasArea(t.getModule())).toList());
    }

    @GetMapping("/{module}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<PdfTemplate>> resolve(@PathVariable String module) {
        return ApiResponse.ok(service.resolve(module));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER','QA_HEAD')")
    public ResponseEntity<ApiResponse<PdfTemplate>> save(@RequestBody PdfTemplate req) {
        products.requireArea(req.getModule());
        return ApiResponse.ok(service.save(req));
    }

    /** Areas that produce PDFs, in display order: [{key, label}]. */
    @GetMapping("/areas")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<java.util.Map<String, String>>>> areas() {
        return ApiResponse.ok(PdfTemplateService.AREAS.stream()
                .filter(products::hasArea)
                .map(k -> java.util.Map.of("key", k, "label", PdfTemplateService.areaLabel(k)))
                .toList());
    }

    /** A two-page sample PDF built from the posted (possibly unsaved) settings. */
    @PostMapping("/sample")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER','QA_HEAD')")
    public ResponseEntity<byte[]> sample(@RequestBody PdfTemplate req) {
        byte[] pdf = service.sample(req);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"pdf-template-sample.pdf\"")
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    // Never deleted: an area's own design is switched off with enabled=false (the default design then applies).
}
