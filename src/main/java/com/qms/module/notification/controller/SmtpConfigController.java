package com.qms.module.notification.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.notification.entity.SmtpConfig;
import com.qms.module.notification.service.SmtpConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.*;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8L — SMTP admin endpoints.
 */
@RestController
@RequestMapping("/api/v1/admin/smtp")
@RequiredArgsConstructor
@Tag(name = "Admin · SMTP", description = "SMTP relay configuration (Phase 4 Stage 8L)")
@SecurityRequirement(name = "bearerAuth")
public class SmtpConfigController {

    private final SmtpConfigService service;

    @Data
    public static class SmtpResponse {
        private Long          id;
        private String        host;
        private Integer       port;
        private String        username;
        /** true when a password ciphertext is present on the row. */
        private boolean       hasPassword;
        private String        fromAddress;
        private String        fromName;
        private Boolean       useAuth;
        private Boolean       useStarttls;
        private Boolean       useSsl;
        private Boolean       isActive;
        private LocalDateTime lastTestAt;
        private String        lastTestResult;
        private LocalDateTime updatedAt;
        private String        updatedBy;
        private boolean       secretBoxAvailable;
    }

    @Data
    public static class SmtpSaveRequest {
        private String  host;
        private Integer port;
        private String  username;
        /** Null = keep existing. Empty string = clear. Otherwise = set. */
        private String  password;
        private String  fromAddress;
        private String  fromName;
        private Boolean useAuth;
        private Boolean useStarttls;
        private Boolean useSsl;
        private Boolean isActive;
    }

    @Data
    public static class TestSendRequest {
        @NotBlank private String to;
        @Size(max = 500) private String message;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Get the current SMTP configuration (password is never returned)")
    public ResponseEntity<ApiResponse<SmtpResponse>> get() {
        SmtpConfig row = service.get();
        return ApiResponse.ok(toResponse(row));
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Upsert SMTP configuration")
    public ResponseEntity<ApiResponse<SmtpResponse>> save(@RequestBody SmtpSaveRequest req) {
        SmtpConfig input = SmtpConfig.builder()
                .host(req.getHost())
                .port(req.getPort())
                .username(req.getUsername())
                .fromAddress(req.getFromAddress())
                .fromName(req.getFromName())
                .useAuth(req.getUseAuth())
                .useStarttls(req.getUseStarttls())
                .useSsl(req.getUseSsl())
                .isActive(req.getIsActive())
                .build();
        SmtpConfig saved = service.save(input, req.getPassword());
        return ApiResponse.ok("SMTP config saved", toResponse(saved));
    }

    @PostMapping("/test-send")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Send a one-off email using the saved SMTP config (updates lastTestAt/Result)")
    public ResponseEntity<ApiResponse<String>> test(@RequestBody TestSendRequest req) {
        return ApiResponse.ok(service.testSend(req.getTo(), req.getMessage()));
    }

    private SmtpResponse toResponse(SmtpConfig row) {
        SmtpResponse r = new SmtpResponse();
        r.setSecretBoxAvailable(service.secretBoxAvailable());
        if (row == null) return r;
        r.setId(row.getId());
        r.setHost(row.getHost());
        r.setPort(row.getPort());
        r.setUsername(row.getUsername());
        r.setHasPassword(row.getPasswordEnc() != null && !row.getPasswordEnc().isBlank());
        r.setFromAddress(row.getFromAddress());
        r.setFromName(row.getFromName());
        r.setUseAuth(row.getUseAuth());
        r.setUseStarttls(row.getUseStarttls());
        r.setUseSsl(row.getUseSsl());
        r.setIsActive(row.getIsActive());
        r.setLastTestAt(row.getLastTestAt());
        r.setLastTestResult(row.getLastTestResult());
        r.setUpdatedAt(row.getUpdatedAt());
        r.setUpdatedBy(row.getUpdatedBy());
        return r;
    }
}
