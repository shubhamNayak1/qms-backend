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

@RestController
@RequestMapping("/api/v1/admin/security-settings")
@RequiredArgsConstructor
@Tag(name = "Admin · Security settings")
@SecurityRequirement(name = "bearerAuth")
public class SecuritySettingsController {

    private final SecuritySettingsService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<SecuritySetting>>> list() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<SecuritySetting>> save(@RequestBody SecuritySetting req) {
        return ApiResponse.ok(service.save(req));
    }
}
