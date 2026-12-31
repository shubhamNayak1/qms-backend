package com.qms.module.user.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.user.dto.request.*;
import com.qms.module.user.dto.response.MeResponse;
import com.qms.module.user.dto.response.TokenResponse;
import com.qms.module.user.service.AuthService;
import com.qms.module.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Login · Token refresh · Logout · Password reset")
public class AuthController {

    private final AuthService authService;
    private final com.qms.security.esign.SignatureGrantStore signatureGrantStore;
    private final UserService userService;
    private final com.qms.module.security.captcha.CaptchaService captcha;

    // ─────────────────────────────────────────────────────────
    // GET /api/v1/auth/me
    // ─────────────────────────────────────────────────────────
    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(
        summary = "Get current user profile and permissions",
        description = """
            Returns the authenticated user's profile together with their
            complete permission payload in three formats optimised for the UI:

            • **permissionSet** – flat Set for O(1) checks (`permissions.has('QMS_APPROVE')`)
            • **permissionsByModule** – grouped map for page-level gating
            • **moduleAccess** – boolean per module for nav-item visibility
            """
    )
    public ResponseEntity<ApiResponse<MeResponse>> me() {
        return ApiResponse.ok(userService.getMe());
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/auth/login
    // ─────────────────────────────────────────────────────────
    @PostMapping("/login")
    @Operation(
        summary = "Authenticate and obtain JWT tokens",
        description = """
            Accepts username **or** email + password.
            Returns an access token and a refresh token of one session.
            Account is locked for 30 min after 5 consecutive failures.
            """
    )
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
            description = "Login successful — tokens returned"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401",
            description = "Invalid credentials"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403",
            description = "Account locked or disabled")
    })
    public ResponseEntity<ApiResponse<TokenResponse>> login(
            @Valid @RequestBody LoginRequest request,
            jakarta.servlet.http.HttpServletRequest http) {
        return ApiResponse.ok("Login successful", authService.login(request, http));
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/auth/captcha
    // ─────────────────────────────────────────────────────────
    @PostMapping("/captcha")
    @Operation(summary = "Whether signing in needs a picture solved, and the picture",
               description = "Asked after several wrong sign-ins in a row (Admin, Security). A picture is good for one try.")
    public ResponseEntity<ApiResponse<com.qms.module.security.captcha.CaptchaService.Challenge>> captcha(
            @RequestBody java.util.Map<String, String> body) {
        return ApiResponse.ok(captcha.challengeFor(body.get("usernameOrEmail")));
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/auth/refresh
    // ─────────────────────────────────────────────────────────
    @PostMapping("/refresh")
    @Operation(
        summary = "Rotate tokens using the refresh token",
        description = """
            Issues a new access + refresh token pair. The old refresh token is
            invalidated immediately (token rotation). Reuse of a rotated token
            ends the session.
            """
    )
    public ResponseEntity<ApiResponse<TokenResponse>> refresh(
            @Valid @RequestBody RefreshTokenRequest request) {
        return ApiResponse.ok("Tokens refreshed", authService.refresh(request));
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/auth/logout
    // ─────────────────────────────────────────────────────────
    @PostMapping("/logout")
    @Operation(
        summary = "Logout — end this session",
        description = """
            Ends this session on the server: both of its tokens stop working.
            The client should discard both tokens immediately.
            """
    )
    public ResponseEntity<ApiResponse<Void>> logout() {
        authService.logout();
        return ApiResponse.noContent("Logged out successfully");
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/auth/e-sign
    // ─────────────────────────────────────────────────────────
    @PostMapping("/e-sign")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(
        summary = "21 CFR Part 11 e-signature verification (Round-2 E3)",
        description = """
            Re-confirms the logged-in user's password before a QMS workflow
            transition. Does NOT issue a new JWT — the caller's existing
            access token continues to authorise the subsequent workflow
            API call. The verification is logged on the audit_log for
            traceability.

            Username on the request MUST match the authenticated principal;
            spoofing is rejected with 403.
            """
    )
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
            description = "Signature verified"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401",
            description = "Incorrect password"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403",
            description = "Username doesn't match the logged-in user")
    })
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> eSign(
            @Valid @RequestBody ESignRequest request) {
        // Password only: the reason is optional. When the user already gave one
        // (void reason, workflow remark) the UI passes it on for the audit trail.
        String reason = request.getComment() == null || request.getComment().isBlank()
                ? null : request.getComment().trim();
        authService.verifyESignature(
                request.getUsername(),
                request.getPassword(),
                request.getMeaning(),
                reason);
        var me = (com.qms.security.UserPrincipal) org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication().getPrincipal();
        // Token the change request carries in X-ESign-Token (see SignatureGateFilter).
        String token = signatureGrantStore.issue(me.getId(), me.getUsername(), request.getMeaning(), reason);
        return ApiResponse.ok("Signature verified", java.util.Map.of(
                "signatureToken", token,
                "expiresInSeconds", com.qms.security.esign.SignatureGrantStore.TTL_SECONDS));
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/auth/forgot-password
    // ─────────────────────────────────────────────────────────
    @PostMapping("/forgot-password")
    @Operation(
        summary = "Initiate forgot-password flow",
        description = """
            Generates a time-limited reset token (2 hours) and sends it to the
            registered email. Response is deliberately identical whether or not
            the email exists to prevent user enumeration.
            """
    )
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request) {
        userService.initiateForgotPassword(request.getEmail());
        return ApiResponse.noContent(
                "If that email is registered, a password reset link has been sent.");
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/auth/reset-password
    // ─────────────────────────────────────────────────────────
    @PostMapping("/reset-password")
    @Operation(
        summary = "Complete password reset using the emailed token",
        description = "Token must be unused and within the 2-hour validity window."
    )
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request) {
        userService.resetPassword(request);
        return ApiResponse.noContent("Password reset successfully. Please log in.");
    }
}
