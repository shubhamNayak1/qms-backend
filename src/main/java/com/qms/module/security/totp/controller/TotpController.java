package com.qms.module.security.totp.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.totp.service.TotpService;
import com.qms.module.security.totp.service.TotpService.EnrolmentResponse;
import com.qms.module.user.entity.User;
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
@RequestMapping("/api/v1/security/totp")
@RequiredArgsConstructor
@Tag(name = "Security · TOTP 2FA")
@SecurityRequirement(name = "bearerAuth")
public class TotpController {

    private final TotpService          totp;
    private final OrgSecurityService   security;

    public record ConfirmRequest(String code) {}
    public record VerifyRequest(String code) {}
    public record VerifyRecoveryRequest(String recoveryCode) {}

    @PostMapping("/enroll")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Start TOTP enrolment for the calling user. Returns the shared secret + otpauth URI; the UI renders the URI as a QR code for Google Authenticator / Authy / 1Password.")
    public ResponseEntity<ApiResponse<EnrolmentResponse>> enroll() {
        User u = me();
        return ApiResponse.ok(totp.enroll(u.getId()));
    }

    @PostMapping("/confirm")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Confirm enrolment by entering the first code from the authenticator. Returns 10 one-time recovery codes — show them once and tell the user to save them.")
    public ResponseEntity<ApiResponse<List<String>>> confirm(@RequestBody ConfirmRequest req) {
        User u = me();
        return ApiResponse.ok(totp.confirm(u.getId(), req.code()));
    }

    @PostMapping("/disable")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> disable() {
        User u = me();
        totp.disable(u.getId());
        return ApiResponse.noContent("TOTP disabled");
    }

    @GetMapping("/status")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> status() {
        User u = me();
        return ApiResponse.ok(Map.of("enabled", totp.isEnabled(u.getId())));
    }

    @PostMapping("/verify")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Verify a TOTP code — called by the login flow between password-check and token-issue when the user has TOTP enabled.")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> verify(@RequestBody VerifyRequest req) {
        User u = me();
        return ApiResponse.ok(Map.of("ok", totp.verifyCode(u.getId(), req.code())));
    }

    @PostMapping("/verify-recovery")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> verifyRecovery(@RequestBody VerifyRecoveryRequest req) {
        User u = me();
        return ApiResponse.ok(Map.of("ok", totp.verifyRecovery(u.getId(), req.recoveryCode())));
    }

    private User me() {
        return security.currentUser().orElseThrow(() -> AppException.forbidden("Authentication required."));
    }
}
