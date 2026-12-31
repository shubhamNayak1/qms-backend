package com.qms.module.notification.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.notification.entity.EmailBranding;
import com.qms.module.notification.entity.EmailTemplate;
import com.qms.module.notification.service.EmailTemplateService;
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
 * Block #17 — admin endpoints for email templates and tenant branding.
 * Only SUPER_ADMIN and QA_MANAGER can edit copy; everyone can read the
 * current branding (the frontend reads it to colour login screens too).
 */
@RestController
@RequestMapping("/api/v1/admin/email")
@RequiredArgsConstructor
@Tag(name = "Email templates")
@SecurityRequirement(name = "bearerAuth")
public class EmailTemplateController {

    private final EmailTemplateService service;

    @GetMapping("/templates")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    public ResponseEntity<ApiResponse<List<EmailTemplate>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/templates/{code}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    public ResponseEntity<ApiResponse<EmailTemplate>> get(@PathVariable String code) {
        return ApiResponse.ok(service.byCode(code));
    }

    @PutMapping("/templates/{code}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<EmailTemplate>> upsert(@PathVariable String code,
                                                             @RequestBody EmailTemplate body) {
        body.setCode(code);
        return ApiResponse.ok(service.upsert(body));
    }

    @GetMapping("/branding")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Return current tenant email branding — anyone authenticated can read this")
    public ResponseEntity<ApiResponse<EmailBranding>> getBranding() {
        return ApiResponse.ok(service.getBranding());
    }

    @PutMapping("/branding")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<EmailBranding>> saveBranding(@RequestBody EmailBranding req) {
        return ApiResponse.ok(service.saveBranding(req));
    }

    @PostMapping("/templates/{code}/preview")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "Render a template with the given variables (no send)")
    public ResponseEntity<ApiResponse<EmailTemplateService.Rendered>> preview(
            @PathVariable String code,
            @RequestBody(required = false) Map<String, Object> vars) {
        return ApiResponse.ok(service.render(code, vars == null ? Map.of() : vars));
    }
}
