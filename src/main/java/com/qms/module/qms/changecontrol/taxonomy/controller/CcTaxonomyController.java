package com.qms.module.qms.changecontrol.taxonomy.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.changecontrol.taxonomy.entity.CcQualitySystem;
import com.qms.module.qms.changecontrol.taxonomy.entity.CcSubtype;
import com.qms.module.qms.changecontrol.taxonomy.service.CcTaxonomyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/qms/cc/taxonomy")
@RequiredArgsConstructor
@Tag(name = "QMS · Change Control taxonomy (Quality System × Subtype)")
@SecurityRequirement(name = "bearerAuth")
public class CcTaxonomyController {

    private final CcTaxonomyService service;

    @GetMapping("/quality-systems")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active Quality Systems (CC category pick-list)")
    public ResponseEntity<ApiResponse<List<CcQualitySystem>>> qualitySystems() {
        return ApiResponse.ok(service.qualitySystems());
    }

    @GetMapping("/subtypes")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active subtypes — pass qualitySystemCode to filter")
    public ResponseEntity<ApiResponse<List<CcSubtype>>> subtypes(
            @RequestParam(required = false) String qualitySystemCode) {
        return ApiResponse.ok(
                qualitySystemCode == null || qualitySystemCode.isBlank()
                        ? service.subtypes()
                        : service.subtypesFor(qualitySystemCode));
    }
}
