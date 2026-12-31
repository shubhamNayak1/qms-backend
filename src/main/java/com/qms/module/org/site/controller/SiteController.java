package com.qms.module.org.site.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.org.site.entity.Site;
import com.qms.module.org.site.entity.UserSite;
import com.qms.module.org.site.service.SiteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

// Explicit bean name — the earlier com.qms.module.org.controller.SiteController
// (singleton site profile at /api/v1/org/site) would otherwise register under
// the same default name ("siteController") and Spring fails context refresh.
// Each controller owns a distinct URL base (/site vs /sites), so renaming the
// bean is safe. Same pattern as multiSiteService below.
@RestController("multiSiteController")
@RequestMapping("/api/v1/org/sites")
@RequiredArgsConstructor
@Tag(name = "Org · Sites")
@SecurityRequirement(name = "bearerAuth")
public class SiteController {

    private final SiteService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Site>>> list() { return ApiResponse.ok(service.list()); }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Site>> get(@PathVariable Long id) { return ApiResponse.ok(service.get(id)); }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<Site>> save(@RequestBody Site req) { return ApiResponse.ok(service.save(req)); }

    @PostMapping("/{siteId}/users/{userId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Grant a cross-site reporting role")
    public ResponseEntity<ApiResponse<UserSite>> grant(@PathVariable Long userId,
                                                       @PathVariable Long siteId,
                                                       @RequestBody Map<String, String> body) {
        UserSite.Scope s = body.get("scope") == null ? UserSite.Scope.READ
                : UserSite.Scope.valueOf(body.get("scope").toUpperCase());
        return ApiResponse.ok(service.grant(userId, siteId, s));
    }

    @PostMapping("/{siteId}/users/{userId}/revoke")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<Void>> revoke(@PathVariable Long userId, @PathVariable Long siteId) {
        service.revoke(userId, siteId);
        return ApiResponse.noContent("Revoked");
    }

    @GetMapping("/users/{userId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<UserSite>>> sitesFor(@PathVariable Long userId) {
        return ApiResponse.ok(service.sitesFor(userId));
    }
}
