package com.qms.module.dms.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.dms.entity.DocNumberConfig;
import com.qms.module.dms.enums.DocumentCategory;
import com.qms.module.dms.repository.DocNumberConfigRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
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

    private final DocNumberConfigRepository repository;

    @Data
    public static class ConfigRequest {
        @NotNull private DocumentCategory category;
        @NotBlank @Size(max = 32) private String prefix;
        @Size(max = 16) private String datePattern;      // optional; defaults to "yyyyMM"
        @Min(2) @Max(8) private Integer sequenceWidth;   // optional; defaults to 4
        @Size(max = 4) private String separator;         // optional; defaults to "-"
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_HEAD','QA_MANAGER')")
    @Operation(summary = "List all per-category doc-number configs")
    public ResponseEntity<ApiResponse<List<DocNumberConfig>>> list() {
        return ApiResponse.ok(repository.findAll());
    }

    @GetMapping("/{category}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Resolve the config for one category (404 if absent → legacy fallback applies)")
    public ResponseEntity<ApiResponse<DocNumberConfig>> getOne(@PathVariable DocumentCategory category) {
        return ApiResponse.ok(repository.findByCategory(category.name())
                .orElseThrow(() -> AppException.notFound("DocNumberConfig", (Object) category.name())));
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_HEAD')")
    @Operation(summary = "Upsert a category's doc-number config")
    public ResponseEntity<ApiResponse<DocNumberConfig>> upsert(@Valid @RequestBody ConfigRequest req) {
        DocNumberConfig row = repository.findByCategory(req.getCategory().name())
                .orElseGet(() -> DocNumberConfig.builder()
                        .category(req.getCategory().name())
                        .build());
        row.setPrefix(req.getPrefix());
        if (req.getDatePattern()   != null) row.setDatePattern(req.getDatePattern());
        if (req.getSequenceWidth() != null) row.setSequenceWidth(req.getSequenceWidth());
        if (req.getSeparator()     != null) row.setSeparator(req.getSeparator());
        row.setUpdatedBy(currentUsername());
        return ApiResponse.ok("Config saved", repository.save(row));
    }

    private String currentUsername() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getName() != null ? a.getName() : "SYSTEM";
    }
}
