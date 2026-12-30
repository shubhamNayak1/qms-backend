package com.qms.module.dms.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.dto.response.DocNumberRuleResponse;
import com.qms.module.dms.service.DocumentNumberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Phase 4 Stage 8G (UR-11) — per-category doc-number prefix config.
 */
@RestController
@RequestMapping("/api/v1/dms/doc-number-config")
@RequiredArgsConstructor
@Tag(name = "DMS — Doc Number Config",
     description = "Per-category doc-number prefix configuration (UR-11)")
@SecurityRequirement(name = "bearerAuth")
public class DocNumberConfigController {

    private final DocumentNumberService service;

    @Data
    public static class ConfigRequest {
        @NotNull private String category;
        @NotBlank @Size(max = 32) private String prefix;
        @Size(max = 16) private String datePattern;      // optional; defaults to "yyyyMM"
        @Min(2) @Max(8) private Integer sequenceWidth;   // optional; defaults to 4
        @Size(max = 4) private String separator;         // optional; defaults to "-"
        private Boolean withDepartment;
        private Boolean withSite;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")   // DocumentNumberService checks the DMS permission
    @Operation(summary = "How numbers are built for every document type")
    public ResponseEntity<ApiResponse<List<DocNumberRuleResponse>>> list() {
        return ApiResponse.ok(service.rules());
    }

    @PutMapping
    @PreAuthorize("isAuthenticated()")   // DocumentNumberService checks the DMS permission
    @Operation(summary = "Change the numbering of one document type", description = "Existing numbers stay as they are.")
    public ResponseEntity<ApiResponse<DocNumberRuleResponse>> save(@Valid @RequestBody ConfigRequest req) {
        return ApiResponse.ok("Numbering saved", service.save(req.getCategory(), req.getPrefix(),
                req.getDatePattern(), req.getSequenceWidth(), req.getSeparator(),
                req.getWithDepartment(), req.getWithSite()));
    }
}
