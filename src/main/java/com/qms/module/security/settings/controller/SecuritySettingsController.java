package com.qms.module.security.settings.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.security.settings.entity.SecuritySetting;
import com.qms.module.security.settings.service.SecuritySettingsService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/security-settings")
@RequiredArgsConstructor
@Tag(name = "Admin · Security settings")
@SecurityRequirement(name = "bearerAuth")
public class SecuritySettingsController {

    private final SecuritySettingsService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<SecuritySetting>>> list() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<SecuritySetting>> save(@RequestBody SecuritySetting req) {
        return ApiResponse.ok(service.save(req));
    }

    /**
     * Phase 4 Stage 9B — tiny public read of the handful of settings
     * the UI needs *before* authentication (e.g. min username length
     * on the Create-User form shown by the Users list, which is itself
     * authenticated — but we also want the same help text on the
     * forgot-password / first-login flows, where exposing only these
     * two scalars is safe). Full settings list stays admin-gated.
     */
    @GetMapping("/public")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> publicSummary() {
        return ApiResponse.ok(Map.of(
                "minUsernameLength",
                service.getInt(SecuritySettingsService.K_MIN_USERNAME_LENGTH)
        ));
    }
}
