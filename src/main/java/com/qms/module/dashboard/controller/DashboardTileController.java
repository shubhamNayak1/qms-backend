package com.qms.module.dashboard.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.dashboard.service.DashboardTileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Dashboard tile visibility — per-role allowlist.
 *
 * Read endpoint (authenticated): returns the tiles the caller should hide.
 * Admin endpoints: list + set the full matrix. Gated behind existing
 * ROLE_MANAGE permission since dashboard config is a config-level change
 * recorded alongside role edits.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Dashboard Tiles", description = "Per-role dashboard tile visibility")
@SecurityRequirement(name = "bearerAuth")
public class DashboardTileController {

    private final DashboardTileService service;

    @GetMapping("/dashboard/my-hidden-tiles")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Tiles that should be hidden for the current user")
    public ResponseEntity<ApiResponse<List<String>>> myHidden() {
        return ApiResponse.ok(service.hiddenTilesForCurrentUser());
    }

    @GetMapping("/admin/dashboard-tiles")
    @PreAuthorize("hasAuthority('ROLE_MANAGE') or hasAuthority('SYSTEM_OVERRIDE')")
    @Operation(summary = "Full per-role hidden-tile matrix")
    public ResponseEntity<ApiResponse<Map<String, List<String>>>> all() {
        return ApiResponse.ok(service.allHidden());
    }

    @PutMapping("/admin/dashboard-tiles/{roleName}")
    @PreAuthorize("hasAuthority('ROLE_MANAGE') or hasAuthority('SYSTEM_OVERRIDE')")
    @Operation(summary = "Replace the hidden-tile list for one role")
    public ResponseEntity<ApiResponse<List<String>>> set(@PathVariable String roleName,
                                                          @RequestBody List<String> hidden) {
        return ApiResponse.ok("Updated", service.setHidden(roleName, hidden));
    }
}
