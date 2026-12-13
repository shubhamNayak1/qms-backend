package com.qms.module.security.menu.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.menu.entity.MenuGrant;
import com.qms.module.security.menu.service.MenuGrantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/menu-grants")
@RequiredArgsConstructor
@Tag(name = "Admin · Menu Gating")
@SecurityRequirement(name = "bearerAuth")
public class MenuGrantController {

    private final MenuGrantService  service;
    private final OrgSecurityService orgSecurity;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<MenuGrant>>> list() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<MenuGrant>> save(@RequestBody MenuGrant req) {
        return ApiResponse.ok("Saved", service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.softDelete(id);
        return ApiResponse.noContent("Deleted");
    }

    @GetMapping("/for-user/{userId}")
    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('QA_MANAGER')")
    @Operation(summary = "Resolve the visible menu keys for a given user")
    public ResponseEntity<ApiResponse<Set<String>>> forUser(@PathVariable Long userId) {
        return ApiResponse.ok(service.visibleMenusFor(userId));
    }

    @GetMapping("/mine")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Visible menu keys for the signed-in user")
    public ResponseEntity<ApiResponse<Set<String>>> mine() {
        Long me = orgSecurity.currentUser().map(u -> u.getId())
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        return ApiResponse.ok(service.visibleMenusFor(me));
    }
}
