package com.qms.module.security.webauthn.service;

import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.AttestedCredentialDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecord;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.AuthenticationParameters;
import com.webauthn4j.data.AuthenticationRequest;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.Challenge;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import com.qms.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.Set;

/**
 * Phase 4 Stage 3F — Signature verification for WebAuthn assertions.
 *
 * Finishes Phase 3 #11, where the service persisted credentials
 * but the "controller verifies the signature against the stored
 * public key" bit was a stub.
 *
 * On an authentication attempt the client POSTs the four pieces
 * webauthn4j needs:
 *   credentialId         (base64url string, matches the one stored
 *                         at register time)
 *   clientDataJSON       raw bytes, base64url-encoded by the client
 *   authenticatorData    raw bytes, base64url-encoded by the client
 *   signature            raw bytes, base64url-encoded by the client
 *
 * And the server already has:
 *   the challenge it issued (from WebAuthnService.issueChallenge)
 *   the stored public key + current sign_count from
 *     WebAuthnCredential
 *   rpId / expected origin from app config
 *
 * verify() returns the new sign_count the caller passes to
 * WebAuthnService.recordSuccessfulAuth() (which applies the
 * monotonic clone-detection check).
 */
@Slf4j
@Component
public class WebAuthnSignatureVerifier {

    private final WebAuthnManager                 manager;
    private final ObjectConverter                 objectConverter;
    private final AttestedCredentialDataConverter acdConverter;

    @Value("${app.webauthn.rp-id:localhost}")
    private String rpId;

    /** CSV list; the first entry is primary, others accepted for dev/staging. */
    @Value("${app.webauthn.origins:https://qms.baserastech.com}")
    private String originsCsv;

    public WebAuthnSignatureVerifier() {
        // Not-trusted attestation path — webauthn4j still enforces the sig
        // check against the stored COSE key, which is the GxP-relevant part.
        // Attestation trust (allow only Yubikey, require FIDO MDS) stays a
        // follow-up decision per customer.
        this.objectConverter = new ObjectConverter();
        this.manager         = WebAuthnManager.createNonStrictWebAuthnManager(objectConverter);
        this.acdConverter    = new AttestedCredentialDataConverter(objectConverter);
    }

    /**
     * Returns the new sign_count reported by the authenticator. Caller
     * is expected to pass it to {@link WebAuthnService#recordSuccessfulAuth}.
     *
     * Throws AppException on any failure (signature invalid, challenge
     * mismatch, rpId mismatch, origin mismatch, user-verification flag
     * missing on an e-sign assertion).
     */
    public long verify(String credentialIdB64u,
                       String clientDataJsonB64u,
                       String authenticatorDataB64u,
                       String signatureB64u,
                       String expectedChallengeB64u,
                       String storedPublicKeyB64u,
                       long   storedSignCount,
                       boolean requireUserVerified) {

        Base64.Decoder dec = Base64.getUrlDecoder();

        byte[] credentialId = dec.decode(stripPad(credentialIdB64u));
        byte[] clientData   = dec.decode(stripPad(clientDataJsonB64u));
        byte[] authData     = dec.decode(stripPad(authenticatorDataB64u));
        byte[] signature    = dec.decode(stripPad(signatureB64u));
        byte[] challenge    = dec.decode(stripPad(expectedChallengeB64u));

        // Rebuild the CredentialRecord from the parts we stored at register
        // time. The stored "public key" field holds the CBOR-encoded COSE
        // key bytes the authenticator emitted; webauthn4j parses that back
        // into an AttestedCredentialData when the full attestation object
        // isn't kept. If a project chose to store the full attestation
        // object instead, swap decodeAttestedCredentialData() for
        // deserializeAttestationObject().
        byte[] cosePublicKey = dec.decode(stripPad(storedPublicKeyB64u));
        AttestedCredentialData acd = acdConverter.convert(cosePublicKey);

        CredentialRecord stored = new CredentialRecordImpl(
                new NoneAttestationStatement(),
                null,                       // uvInitialized — unknown at this point
                null,                       // backupEligible
                null,                       // backupState
                storedSignCount,            // counter (monotonic guard lives in WebAuthnService)
                acd,
                null,                       // authenticator extensions
                null,                       // collected client data (verified below, not persisted)
                null,                       // client extensions
                null);                      // transports

        Origin[] origins = java.util.Arrays.stream(originsCsv.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(Origin::new).toArray(Origin[]::new);
        ServerProperty server = new ServerProperty(
                Set.of(origins),
                rpId,
                (Challenge) new DefaultChallenge(challenge),
                null);                      // tokenBindingId — unused

        AuthenticationRequest req = new AuthenticationRequest(
                credentialId, authData, clientData, signature);
        AuthenticationParameters params = new AuthenticationParameters(
                server, stored, null, true, requireUserVerified);

        try {
            AuthenticationData data = manager.parse(req);
            manager.validate(data, params);
            Long count = data.getAuthenticatorData() == null
                    ? null : data.getAuthenticatorData().getSignCount();
            return count == null ? storedSignCount : count;
        } catch (Exception e) {
            log.warn("WebAuthn signature verification failed: {}", e.getMessage());
            throw AppException.badRequest("WebAuthn signature verification failed: " + e.getMessage());
        }
    }

    private String stripPad(String s) {
        if (s == null) return "";
        return s.endsWith("=") ? s.replaceAll("=+$", "") : s;
    }
}
