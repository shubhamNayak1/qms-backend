package com.qms.common.crypto;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Phase 4 Stage 8L — tiny symmetric encryption helper for storing
 * admin-supplied secrets (SMTP password, S3 secret key, …) that
 * must be recoverable at send time.
 *
 * Algorithm: AES-GCM, 256-bit key, 12-byte IV. Ciphertext is
 * {@code base64(iv || ciphertext || tag)} — the standard JCE AES-GCM
 * layout. The IV is random per call so repeated encrypts of the same
 * plaintext yield distinct ciphertexts, preventing replay fingerprints.
 *
 * Key source — {@code qms.security.data-key} property (typically wired
 * to the {@code QMS_SECRET_KEY} env var). Must decode to exactly 32
 * bytes. When unset:
 *  - {@link #isAvailable()} returns false;
 *  - {@link #encrypt(String)} throws IllegalStateException (callers
 *    gate on isAvailable before offering to save);
 *  - {@link #decrypt(String)} returns null so stale rows never leak
 *    cleartext silently.
 *
 * Never log the key or plaintext. The admin UI gets a boolean from
 * {@link #isAvailable()} so it can show "key not configured" guidance
 * without needing the key itself.
 */
@Slf4j
@Component
public class SecretBox {

    private static final int IV_LEN  = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;

    public SecretBox(@Value("${qms.security.data-key:}") String keyB64) {
        SecretKeySpec parsed = null;
        if (keyB64 != null && !keyB64.isBlank()) {
            try {
                byte[] bytes = Base64.getDecoder().decode(keyB64.trim());
                if (bytes.length != 32) {
                    log.warn("qms.security.data-key is not 32 bytes ({} bytes decoded) — secret box disabled.", bytes.length);
                } else {
                    parsed = new SecretKeySpec(bytes, "AES");
                }
            } catch (IllegalArgumentException e) {
                log.warn("qms.security.data-key is not valid base64 — secret box disabled.");
            }
        } else {
            log.info("qms.security.data-key not set — SecretBox disabled. "
                    + "Admin UI will refuse to save encrypted secrets.");
        }
        this.key = parsed;
    }

    public boolean isAvailable() {
        return key != null;
    }

    public String encrypt(String plaintext) {
        if (key == null) {
            throw new IllegalStateException(
                    "qms.security.data-key is not configured — refusing to encrypt a secret.");
        }
        if (plaintext == null) return null;
        try {
            byte[] iv = new byte[IV_LEN];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plaintext.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            ByteBuffer buf = ByteBuffer.allocate(iv.length + ct.length);
            buf.put(iv);
            buf.put(ct);
            return Base64.getEncoder().encodeToString(buf.array());
        } catch (Exception e) {
            // Swallow the stack to avoid leaking plaintext; summary only.
            log.error("SecretBox.encrypt failed: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("Encryption failed.");
        }
    }

    /** Returns null on absent key or malformed input; never throws. */
    public String decrypt(String ciphertextB64) {
        if (key == null || ciphertextB64 == null || ciphertextB64.isBlank()) return null;
        try {
            byte[] raw = Base64.getDecoder().decode(ciphertextB64);
            if (raw.length <= IV_LEN) return null;
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(raw, 0, iv, 0, IV_LEN);
            byte[] ct = new byte[raw.length - IV_LEN];
            System.arraycopy(raw, IV_LEN, ct, 0, ct.length);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] pt = c.doFinal(ct);
            return new String(pt, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("SecretBox.decrypt failed: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
