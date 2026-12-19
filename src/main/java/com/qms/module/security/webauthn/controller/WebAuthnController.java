package com.qms.module.security.webauthn.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.security.webauthn.entity.WebAuthnChallenge;
import com.qms.module.security.webauthn.entity.WebAuthnCredential;
import com.qms.module.security.webauthn.service.WebAuthnService;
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
 * Phase 3 Block #11 — WebAuthn endpoints.
 *
 * Signature verification itself lives at the controller edge (plug in
 * webauthn4j or similar). This controller's shape is intentionally
 * identical to the SimpleWebAuthn JS SDK so the frontend stays
 * standard — the actual verification call just hasn't been wired in
 * yet (follow-up: add webauthn4j dep + verifier bean).
 */
@RestController
@RequestMapping("/api/v1/security/webauthn")
@RequiredArgsConstructor
@Tag(name = "Security · WebAuthn / FIDO2")
@SecurityRequirement(name = "bearerAuth")
public class WebAuthnController {

    private final WebAuthnService service;

    @GetMapping("/credentials")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<WebAuthnCredential>>> list() {
        return ApiResponse.ok(service.myCredentials());
    }

    @PostMapping("/begin-register")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Issue a REGISTER challenge for the current user")
    public ResponseEntity<ApiResponse<Map<String, String>>> beginRegister() {
        return ApiResponse.ok(Map.of("challenge",
                service.issueChallenge(WebAuthnChallenge.Purpose.REGISTER, null, null)));
    }

    @PostMapping("/finish-register")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Save a newly registered authenticator")
    public ResponseEntity<ApiResponse<WebAuthnCredential>> finishRegister(@RequestBody RegisterRequest req) {
        return ApiResponse.ok(service.register(
                req.challenge(), req.credentialId(), req.publicKey(),
                req.aaguid(), req.attestationFmt(), req.transports(), req.label()));
    }

    @PostMapping("/begin-auth")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Issue an AUTHENTICATE challenge")
    public ResponseEntity<ApiResponse<Map<String, Object>>> beginAuth() {
        String c = service.issueChallenge(WebAuthnChallenge.Purpose.AUTHENTICATE, null, null);
        return ApiResponse.ok(Map.of(
                "challenge", c,
                "allowCredentials", service.myCredentials().stream()
                        .filter(cred -> !cred.isDisabled())
                        .map(cred -> Map.of(
                                "id", cred.getCredentialId(),
                                "transports", cred.getTransports() == null ? "" : cred.getTransports()))
                        .toList()
        ));
    }

    @PostMapping("/finish-auth")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Verify a WebAuthn authentication assertion and bump sign_count")
    public ResponseEntity<ApiResponse<WebAuthnCredential>> finishAuth(@RequestBody FinishAuthRequest req) {
        return ApiResponse.ok(service.authenticate(
                req.challenge(), req.credentialId(),
                req.clientDataJson(), req.authenticatorData(), req.signature(),
                WebAuthnChallenge.Purpose.AUTHENTICATE));
    }

    @PostMapping("/begin-esign")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Issue an ESIGN challenge tied to a specific QMS record id")
    public ResponseEntity<ApiResponse<Map<String, String>>> beginEsign(@RequestBody EsignBeginRequest req) {
        return ApiResponse.ok(Map.of("challenge",
                service.issueChallenge(WebAuthnChallenge.Purpose.ESIGN, req.recordType(), req.recordId())));
    }

    /**
     * Phase 4 Stage 7J — finish an ESIGN assertion. Same path as
     * finish-auth but enforces user-verified (biometric / PIN) and
     * matches against the ESIGN challenge purpose so a plain
     * AUTHENTICATE challenge cannot be reused to e-sign a record.
     */
    @PostMapping("/finish-esign")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Verify a WebAuthn ESIGN assertion (user-verified required)")
    public ResponseEntity<ApiResponse<WebAuthnCredential>> finishEsign(@RequestBody FinishAuthRequest req) {
        return ApiResponse.ok(service.authenticate(
                req.challenge(), req.credentialId(),
                req.clientDataJson(), req.authenticatorData(), req.signature(),
                WebAuthnChallenge.Purpose.ESIGN));
    }

    @PostMapping("/credentials/{id}/disable")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> disable(@PathVariable Long id) {
        service.disable(id);
        return ApiResponse.noContent("Credential disabled");
    }

    @PatchMapping("/credentials/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> rename(@PathVariable Long id, @RequestBody Map<String, String> body) {
        service.rename(id, body.get("label"));
        return ApiResponse.noContent("Renamed");
    }

    public record RegisterRequest(String challenge, String credentialId, String publicKey,
                                  String aaguid, String attestationFmt, String transports,
                                  String label) {}
    /**
     * Phase 4 Stage 7J — the real assertion payload. The browser's
     * navigator.credentials.get() emits clientDataJSON +
     * authenticatorData + signature; server verifies all three.
     * Legacy newSignCount field has been dropped — the trusted count
     * now comes from the verified authenticatorData.
     */
    public record FinishAuthRequest(String challenge, String credentialId,
                                     String clientDataJson, String authenticatorData,
                                     String signature) {}
    public record EsignBeginRequest(String recordType, Long recordId) {}
}
