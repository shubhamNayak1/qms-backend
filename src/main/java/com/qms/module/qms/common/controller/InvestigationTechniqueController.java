package com.qms.module.qms.common.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.common.entity.InvestigationTechnique;
import com.qms.module.qms.common.repository.InvestigationTechniqueRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Stage 15A (Batch-7) — read-only catalogue endpoint for the 10 canonical
 * investigation techniques. Consumed by the Deviation Investigation tab.
 */
@RestController
@RequestMapping("/api/v1/qms/investigation-techniques")
@RequiredArgsConstructor
@Tag(name = "Investigation Technique Catalogue",
     description = "Canonical investigation techniques (5-Why, Fishbone, FTA, FMEA, …)")
@SecurityRequirement(name = "bearerAuth")
public class InvestigationTechniqueController {

    private final InvestigationTechniqueRepository repo;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active investigation techniques (sorted)")
    public ResponseEntity<ApiResponse<List<InvestigationTechnique>>> list() {
        return ApiResponse.ok(repo.findAllByActiveTrueOrderBySortOrderAsc());
    }
}
