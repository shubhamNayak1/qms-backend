package com.qms.module.qms.common.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.common.entity.RootCauseCategory;
import com.qms.module.qms.common.repository.RootCauseCategoryRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Stage 15A (Batch-6) — read-only catalogue endpoint for the 32 standard
 * root-cause categories. Consumed by the CAPA RCA form so analysts can
 * multi-pick codes grouped under 6M families.
 */
@RestController
@RequestMapping("/api/v1/qms/root-cause-categories")
@RequiredArgsConstructor
@Tag(name = "Root-cause Category Catalogue",
     description = "Canonical 32-row catalogue grouped by 6M family (MAN/MACHINE/MATERIAL/METHOD/MEASUREMENT/ENVIRONMENT)")
@SecurityRequirement(name = "bearerAuth")
public class RootCauseCategoryController {

    private final RootCauseCategoryRepository repo;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active root-cause categories (grouped by family, then sort order)")
    public ResponseEntity<ApiResponse<List<RootCauseCategory>>> list() {
        return ApiResponse.ok(repo.findAllByActiveTrueOrderByFamilyAscSortOrderAsc());
    }
}
