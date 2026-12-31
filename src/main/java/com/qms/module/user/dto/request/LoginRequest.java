package com.qms.module.user.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
@Schema(description = "Login credentials — accepts username OR email")
public class LoginRequest {

    @NotBlank(message = "Username or email is required")
    @Schema(example = "john.doe", description = "Username or registered email address")
    private String usernameOrEmail;

    @NotBlank(message = "Password is required")
    @Schema(example = "SecurePass@123")
    private String password;

    // Phase 4 Stage 7I — TOTP step-up.
    // When the user has TOTP enabled, one of the two below MUST be
    // supplied. Server replies with LOGIN_TOTP_REQUIRED (401) when
    // both are missing so the client can prompt for a code without
    // re-asking for the password.
    @Schema(example = "123456", description = "6-digit TOTP code when TOTP is enabled on the account")
    private String totpCode;

    @Schema(description = "One-time recovery code (used in place of totpCode when the authenticator is lost)")
    private String totpRecoveryCode;

    @Schema(description = "Id of the sign-in picture, once POST /auth/captcha says one is needed")
    private String captchaId;

    @Schema(description = "The characters shown in the picture")
    private String captchaAnswer;
}
