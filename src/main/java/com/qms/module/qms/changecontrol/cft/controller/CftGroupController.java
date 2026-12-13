package com.qms.module.qms.changecontrol.cft.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.changecontrol.cft.entity.CftGroup;
import com.qms.module.qms.changecontrol.cft.repository.CftGroupRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Phase 4 Stage 7E — read-only CFT master endpoints.
 *
 * Admin edits land through a separate admin API later; the Reviewer UI
 * only needs the active list to render the dropdown.
 */
@RestController
@RequestMapping("/api/v1/qms/cc/cft")
@RequiredArgsConstructor
@Tag(name = "CC CFT Groups", description = "Cross-Functional Team rosters for Change Control reviewer-side selection")
@SecurityRequirement(name = "bearerAuth")
public class CftGroupController {

    private final CftGroupRepository repo;

    @GetMapping("/groups")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active CFT groups (sorted by sort_order, then name)")
    public ResponseEntity<ApiResponse<List<CftGroup>>> groups() {
        return ApiResponse.ok(repo.findAllByActiveTrueOrderBySortOrderAscNameAsc());
    }
}
