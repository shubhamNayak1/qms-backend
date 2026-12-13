package com.qms.module.security.webauthn.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.webauthn.entity.WebAuthnChallenge;
import com.qms.module.security.webauthn.entity.WebAuthnCredential;
import com.qms.module.security.webauthn.repository.WebAuthnChallengeRepository;
import com.qms.module.security.webauthn.repository.WebAuthnCredentialRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

/**
 * Phase 3 Block #11 — WebAuthn/FIDO2 2FA service.
 *
 * Shape the server has to play:
 *   1. /begin-register  issue challenge → stored row, returned base64url.
 *                       Frontend calls navigator.credentials.create() with
 *                       rpId + challenge.
 *   2. /finish-register save the attestation payload (clientDataJSON,
 *                       attestationObject, transports). We store the
 *                       credential_id + the public key bytes verbatim
 *                       for later verification. Signature verification is
 *                       done by a WebAuthn library at the controller edge;
 *                       this service owns persistence + counter checks.
 *   3. /begin-auth      issue AUTHENTICATE challenge.
 *   4. /finish-auth     the controller verifies the signature against the
 *                       stored public key, then calls recordSuccessfulAuth
 *                       which bumps sign_count (rejecting sign_count ≤ old).
 *   5. /begin-esign     issue ESIGN challenge tied to a specific record
 *                       id so the e-sig audit trail can replay it later.
 *
 * Challenge TTL: 5 minutes. Consumed challenges stay in the ledger for
 * audit — the UNIQUE on `challenge` ensures no replay of the base64url.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebAuthnService {

    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    private static final SecureRandom RNG = new SecureRandom();

    private final WebAuthnCredentialRepository credRepo;
    private final WebAuthnChallengeRepository  challengeRepo;
    private final OrgSecurityService           orgSecurity;
    // Phase 4 Stage 7J — real signature verification (was previously a stub
    // with client-supplied newSignCount, which an attacker could tamper with).
    private final WebAuthnSignatureVerifier    verifier;

    // ── Challenge issue / consume ──

    @Transactional
    public String issueChallenge(WebAuthnChallenge.Purpose purpose,
                                 String tieToRecordType, Long tieToRecordId) {
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        byte[] bytes = new byte[32];
        RNG.nextBytes(bytes);
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime now = ZoneIds.nowApp();
        challengeRepo.save(WebAuthnChallenge.builder()
                .userId(me.getId())
                .challenge(challenge)
                .purpose(purpose)
                .tieToRecordType(tieToRecordType)
                .tieToRecordId(tieToRecordId)
                .issuedAt(now)
                .expiresAt(now.plus(CHALLENGE_TTL))
                .build());
        return challenge;
    }

    /** Validates (purpose, not-expired, not-consumed, owner), then marks consumed. */
    @Transactional
    public WebAuthnChallenge consumeChallenge(String challenge, WebAuthnChallenge.Purpose expected) {
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        WebAuthnChallenge row = challengeRepo.findByChallengeAndIsDeletedFalse(challenge)
                .orElseThrow(() -> AppException.badRequest("Challenge not found."));
        if (row.isConsumed())                 throw AppException.badRequest("Challenge already consumed.");
        if (row.getPurpose() != expected)     throw AppException.badRequest("Challenge purpose mismatch.");
        if (!row.getUserId().equals(me.getId()))
                                              throw AppException.forbidden("Challenge belongs to another user.");
        if (row.getExpiresAt().isBefore(ZoneIds.nowApp()))
                                              throw AppException.badRequest("Challenge expired.");
        row.setConsumed(true);
        return challengeRepo.save(row);
    }

    // ── Credentials ──

    @Transactional(readOnly = true)
    public List<WebAuthnCredential> myCredentials() {
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        return credRepo.findAllByUserIdAndIsDeletedFalse(me.getId());
    }

    @Transactional(readOnly = true)
    public List<WebAuthnCredential> activeCredentialsFor(Long userId) {
        return credRepo.findAllByUserIdAndIsDeletedFalseAndDisabledFalse(userId);
    }

    @Transactional
    public WebAuthnCredential register(String challenge,
                                       String credentialId, String publicKey,
                                       String aaguid, String attestationFmt,
                                       String transports, String label) {
        WebAuthnChallenge c = consumeChallenge(challenge, WebAuthnChallenge.Purpose.REGISTER);
        credRepo.findByCredentialIdAndIsDeletedFalse(credentialId).ifPresent(dup -> {
            throw AppException.badRequest("Credential already registered.");
        });
        WebAuthnCredential cred = WebAuthnCredential.builder()
                .userId(c.getUserId())
                .credentialId(credentialId)
                .publicKey(publicKey)
                .aaguid(aaguid)
                .attestationFmt(attestationFmt)
                .transports(transports)
                .label(label)
                .signCount(0L)
                .build();
        return credRepo.save(cred);
    }

    /**
     * Phase 4 Stage 7J — end-to-end AUTHENTICATE / ESIGN finish.
     *
     * The controller passes the raw assertion parts the browser's
     * navigator.credentials.get() produced. This method:
     *   1. Consumes the matching challenge (ensures issued, unexpired,
     *      not previously consumed, and bound to the expected purpose).
     *   2. Loads the stored credential by credentialId.
     *   3. Delegates to {@link WebAuthnSignatureVerifier#verify} to
     *      prove the signature matches the stored public key over the
     *      authenticator data + client-data hash against our challenge.
     *   4. Records the new sign_count (monotonic — clone-detection).
     *
     * requireUserVerified=true on the ESIGN path forces a biometric /
     * PIN prompt, which is what GxP e-sig expects.
     */
    @Transactional
    public WebAuthnCredential authenticate(String challenge, String credentialId,
                                            String clientDataJsonB64u,
                                            String authenticatorDataB64u,
                                            String signatureB64u,
                                            WebAuthnChallenge.Purpose expectedPurpose) {
        WebAuthnChallenge c = consumeChallenge(challenge, expectedPurpose);
        WebAuthnCredential cred = credRepo.findByCredentialIdAndIsDeletedFalse(credentialId)
                .orElseThrow(() -> AppException.badRequest("Unknown credential."));
        if (cred.isDisabled()) throw AppException.forbidden("Credential is disabled.");
        // Bind the assertion to the current user — a cross-account
        // replay (same browser, different session) would otherwise
        // pass the signature check.
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        if (!cred.getUserId().equals(me.getId())) {
            throw AppException.forbidden("Credential does not belong to the current user.");
        }
        boolean requireUV = expectedPurpose == WebAuthnChallenge.Purpose.ESIGN;
        long newSignCount = verifier.verify(
                cred.getCredentialId(),
                clientDataJsonB64u,
                authenticatorDataB64u,
                signatureB64u,
                c.getChallenge(),
                cred.getPublicKey(),
                cred.getSignCount() == null ? 0L : cred.getSignCount(),
                requireUV);
        return recordSuccessfulAuth(credentialId, newSignCount);
    }

    /**
     * Legacy path — direct sign_count bump without verification.
     * Kept for admin tooling; the regular /finish-auth and
     * /finish-esign endpoints now go through {@link #authenticate}.
     */
    @Transactional
    public WebAuthnCredential recordSuccessfulAuth(String credentialId, long newSignCount) {
        WebAuthnCredential cred = credRepo.findByCredentialIdAndIsDeletedFalse(credentialId)
                .orElseThrow(() -> AppException.badRequest("Unknown credential."));
        if (cred.isDisabled()) throw AppException.forbidden("Credential is disabled.");
        if (newSignCount != 0 && newSignCount <= cred.getSignCount()) {
            cred.setDisabled(true);
            credRepo.save(cred);
            throw AppException.badRequest(
                "Signing counter did not advance — possible cloned authenticator. Credential disabled.");
        }
        cred.setSignCount(newSignCount);
        cred.setLastUsedAt(ZoneIds.nowApp());
        return credRepo.save(cred);
    }

    @Transactional
    public void disable(Long credentialId) {
        WebAuthnCredential c = credRepo.findById(credentialId)
                .orElseThrow(() -> AppException.notFound("WebAuthnCredential", credentialId));
        c.setDisabled(true);
        credRepo.save(c);
    }

    @Transactional
    public void rename(Long credentialId, String label) {
        WebAuthnCredential c = credRepo.findById(credentialId)
                .orElseThrow(() -> AppException.notFound("WebAuthnCredential", credentialId));
        c.setLabel(label);
        credRepo.save(c);
    }
}
