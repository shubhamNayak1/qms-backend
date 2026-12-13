package com.qms.module.org.master.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.org.master.entity.Location;
import com.qms.module.org.master.service.LocationService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/org/locations")
@RequiredArgsConstructor
@Tag(name = "Org · Locations")
@SecurityRequirement(name = "bearerAuth")
public class LocationController {

    private final LocationService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Location>>> list(
            @RequestParam(required = false) Long siteId) {
        return ApiResponse.ok(siteId == null ? service.list() : service.listBySite(siteId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Location>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Location>> save(@RequestBody Location req) {
        return ApiResponse.ok("Saved", service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.softDelete(id);
        return ApiResponse.noContent("Deleted");
    }
}
