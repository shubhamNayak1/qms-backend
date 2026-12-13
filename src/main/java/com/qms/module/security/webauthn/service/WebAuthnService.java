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
     * After the controller verifies the signature against the stored public key,
     * it calls this. We enforce monotonic sign_count to reject cloned
     * authenticators and stamp lastUsedAt.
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
