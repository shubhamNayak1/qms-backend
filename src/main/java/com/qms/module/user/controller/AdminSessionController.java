package com.qms.module.user.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.user.entity.UserSession;
import com.qms.module.user.service.UserSessionService;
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
 * Block #25 — admin view of live and historical user sessions, plus the
 * two destructive operations (revoke one, sign-out-everywhere).
 * SUPER_ADMIN only; the audit module's own trail captures each call.
 */
@RestController
@RequestMapping("/api/v1/admin/sessions")
@RequiredArgsConstructor
@Tag(name = "Admin · sessions")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class AdminSessionController {

    private final UserSessionService service;

    @GetMapping
    @Operation(summary = "List every active session across the tenant")
    public ResponseEntity<ApiResponse<List<UserSession>>> allActive(org.springframework.security.core.Authentication me) {
        boolean support = me.getAuthorities().stream().anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        return ApiResponse.ok(service.allActive(support));
    }

    @GetMapping("/user/{userId}")
    @Operation(summary = "List all sessions (active and revoked) for one user")
    public ResponseEntity<ApiResponse<List<UserSession>>> forUser(@PathVariable Long userId) {
        return ApiResponse.ok(service.allFor(userId));
    }

    @PostMapping("/{sessionId}/revoke")
    @Operation(summary = "Revoke a single session")
    public ResponseEntity<ApiResponse<Void>> revoke(@PathVariable Long sessionId) {
        service.revoke(sessionId, "ADMIN_REVOKE");
        return ApiResponse.noContent("Session revoked");
    }

    @PostMapping("/user/{userId}/revoke-all")
    @Operation(summary = "Revoke every active session for a user (sign-out-everywhere)")
    public ResponseEntity<ApiResponse<Map<String, Object>>> revokeAll(@PathVariable Long userId) {
        int n = service.revokeAllForUser(userId, "ADMIN_SIGN_OUT_ALL");
        return ApiResponse.ok(Map.of("revokedCount", n));
    }
}
