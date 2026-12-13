package com.qms.module.org.master.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.org.master.entity.Designation;
import com.qms.module.org.master.service.DesignationService;
import com.qms.module.org.master.service.DesignationBackfillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/org/designations")
@RequiredArgsConstructor
@Tag(name = "Org · Designations")
@SecurityRequirement(name = "bearerAuth")
public class DesignationController {

    private final DesignationService          service;
    private final DesignationBackfillService  backfillService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Designation>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/active")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Designation>>> active() {
        return ApiResponse.ok(service.activeByRank());
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Designation>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Designation>> save(@RequestBody Designation req) {
        return ApiResponse.ok("Saved", service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.softDelete(id);
        return ApiResponse.noContent("Deleted");
    }

    /**
     * Phase 4 Stage 7K — admin-triggered re-run of the designation
     * string → designation_id backfill. V93 runs it once at migration
     * time; this endpoint lets the admin re-run after seeding new
     * Designation master rows, and returns a report listing unmatched
     * users so the operator can either create the missing master row
     * or correct the free-text column.
     */
    @PostMapping("/backfill")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Re-run the designation-string → designation_id backfill; returns a report of unmatched users")
    public ResponseEntity<ApiResponse<Map<String, Object>>> backfill() {
        return ApiResponse.ok("Backfill complete", backfillService.runBackfill());
    }
}
