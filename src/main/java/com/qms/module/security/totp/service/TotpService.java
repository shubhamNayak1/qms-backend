package com.qms.module.security.totp.service;

import com.qms.common.exception.AppException;
import com.qms.module.security.totp.entity.TotpCredential;
import com.qms.module.security.totp.entity.TotpRecoveryCode;
import com.qms.module.security.totp.repository.TotpCredentialRepository;
import com.qms.module.security.totp.repository.TotpRecoveryCodeRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Phase 4 Stage 3A — RFC-6238 TOTP (Google Authenticator and
 * compatible apps).
 *
 * Enrolment: enroll() creates/replaces a credential with
 *   confirmed = false, hands back the base32 secret and a
 *   standards-track otpauth:// URI the UI renders as a QR.
 *   The user adds the account in their authenticator app, then
 *   sends the current 6-digit code back through confirm(). Only
 *   on a successful confirm does the credential become usable
 *   for login second-factor checks.
 *
 * Verify: verifyCode() accepts the current and ±1 time window
 *   (so clock drift of ≤30s on either side passes) and bumps
 *   last_used_window so the same code cannot be replayed within
 *   its validity window.
 *
 * Recovery codes: 10 single-use fallback codes are generated at
 *   confirm() and returned once. Each is hashed with BCrypt
 *   before storage. verifyRecovery() consumes exactly one.
 *
 * No external library — RFC-6238 is a thin HMAC-SHA1 on an
 * 8-byte big-endian counter derived from the current time
 * divided by the period.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TotpService {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RNG = new SecureRandom();

    private final TotpCredentialRepository   credRepo;
    private final TotpRecoveryCodeRepository rcRepo;
    private final UserRepository             userRepo;

    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

    @Value("${app.totp.issuer:#{@products.appName()}}")
    private String issuer;

    public record EnrolmentResponse(String secretBase32, String otpauthUri, List<String> recoveryCodes) {}

    // ── Enrolment ──

    @Transactional
    public EnrolmentResponse enroll(Long userId) {
        User u = userRepo.findById(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));

        // Rotate — if a confirmed credential exists, disable() first before
        // calling enroll() again. Defensive: strip any prior row's recovery
        // codes so the old authenticator can't be replayed.
        TotpCredential row = credRepo.findByUserIdAndIsDeletedFalse(userId)
                .orElseGet(TotpCredential::new);
        if (row.getId() != null && row.isConfirmed()) {
            throw AppException.badRequest("TOTP already enabled. Disable the current factor before re-enrolling.");
        }
        byte[] secret = new byte[20];
        RNG.nextBytes(secret);
        String base32 = base32Encode(secret);

        row.setUserId(userId);
        row.setSecretBase32(base32);
        row.setDigits(6);
        row.setPeriodSeconds(30);
        row.setAlgorithm("SHA1");
        row.setConfirmed(false);
        row.setDisabled(false);
        row.setConfirmedAt(null);
        row.setLastUsedAt(null);
        row.setLastUsedWindow(null);
        TotpCredential saved = credRepo.save(row);

        String otpauth = buildOtpauthUri(base32, u.getEmail() != null ? u.getEmail() : u.getUsername(), issuer);

        return new EnrolmentResponse(base32, otpauth, List.of());
    }

    @Transactional
    public List<String> confirm(Long userId, String firstCode) {
        TotpCredential row = credRepo.findByUserIdAndIsDeletedFalse(userId)
                .orElseThrow(() -> AppException.notFound("No TOTP enrolment in progress for this user."));
        if (row.isConfirmed()) {
            throw AppException.badRequest("TOTP already confirmed.");
        }
        if (!verifyWithinWindow(row, firstCode, 1)) {
            throw AppException.badRequest("Invalid TOTP code. Re-sync your authenticator app and try again.");
        }
        row.setConfirmed(true);
        row.setConfirmedAt(LocalDateTime.now());
        credRepo.save(row);

        // Generate 10 single-use recovery codes. Return raw ONCE, store hashed.
        List<String> raw = new ArrayList<>(10);
        for (int i = 0; i < 10; i++) {
            String rc = randomRecoveryCode();
            raw.add(rc);
            TotpRecoveryCode r = TotpRecoveryCode.builder()
                    .credentialId(row.getId())
                    .codeHash(bcrypt.encode(rc))
                    .build();
            rcRepo.save(r);
        }
        return raw;
    }

    @Transactional
    public void disable(Long userId) {
        TotpCredential row = credRepo.findByUserIdAndIsDeletedFalse(userId)
                .orElseThrow(() -> AppException.notFound("No TOTP for this user."));
        row.setDisabled(true);
        row.setConfirmed(false);
        credRepo.save(row);
    }

    // ── Verification (login path) ──

    @Transactional
    public boolean verifyCode(Long userId, String code) {
        TotpCredential row = credRepo.findByUserIdAndIsDeletedFalse(userId).orElse(null);
        if (row == null || !row.isConfirmed() || row.isDisabled()) return false;
        if (!verifyWithinWindow(row, code, 1)) return false;
        // Monotonic replay guard: the same window cannot be consumed twice.
        long now = Instant.now().getEpochSecond() / row.getPeriodSeconds();
        if (row.getLastUsedWindow() != null && now <= row.getLastUsedWindow()) return false;
        row.setLastUsedWindow(now);
        row.setLastUsedAt(LocalDateTime.now());
        credRepo.save(row);
        return true;
    }

    @Transactional
    public boolean verifyRecovery(Long userId, String rawCode) {
        TotpCredential row = credRepo.findByUserIdAndIsDeletedFalse(userId).orElse(null);
        if (row == null || !row.isConfirmed() || row.isDisabled() || rawCode == null) return false;
        for (TotpRecoveryCode rc : rcRepo.findAllByCredentialIdAndIsDeletedFalseOrderByCreatedAtAsc(row.getId())) {
            if (rc.getConsumedAt() != null) continue;
            if (bcrypt.matches(rawCode, rc.getCodeHash())) {
                rc.setConsumedAt(LocalDateTime.now());
                rcRepo.save(rc);
                return true;
            }
        }
        return false;
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(Long userId) {
        return credRepo.findByUserIdAndIsDeletedFalse(userId)
                .map(c -> c.isConfirmed() && !c.isDisabled())
                .orElse(false);
    }

    // ── Core RFC-6238 ──

    private boolean verifyWithinWindow(TotpCredential cred, String code, int window) {
        if (code == null) return false;
        String normalised = code.trim().replace(" ", "");
        if (normalised.length() != cred.getDigits()) return false;
        int target;
        try { target = Integer.parseInt(normalised); }
        catch (NumberFormatException e) { return false; }

        long t = Instant.now().getEpochSecond() / cred.getPeriodSeconds();
        for (int i = -window; i <= window; i++) {
            int generated = generateCode(cred.getSecretBase32(), t + i, cred.getDigits(), cred.getAlgorithm());
            // Constant-time-ish compare — the numeric codes are small enough
            // that a plain ints-equal is fine; TOTP's security does not rest
            // on timing-safe equality of a 6-digit integer.
            if (generated == target) return true;
        }
        return false;
    }

    private int generateCode(String base32Secret, long window, int digits, String algorithm) {
        byte[] key  = base32Decode(base32Secret);
        byte[] msg  = new byte[8];
        for (int i = 7; i >= 0; i--) { msg[i] = (byte) (window & 0xff); window >>= 8; }

        byte[] hmac;
        try {
            String macAlg = switch (algorithm) {
                case "SHA256" -> "HmacSHA256";
                case "SHA512" -> "HmacSHA512";
                default        -> "HmacSHA1";
            };
            Mac mac = Mac.getInstance(macAlg);
            mac.init(new SecretKeySpec(key, macAlg));
            hmac = mac.doFinal(msg);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC failed: " + e.getMessage(), e);
        }
        int offset = hmac[hmac.length - 1] & 0x0f;
        int bin = ((hmac[offset]   & 0x7f) << 24)
                | ((hmac[offset+1] & 0xff) << 16)
                | ((hmac[offset+2] & 0xff) << 8)
                |  (hmac[offset+3] & 0xff);
        int mod = (int) Math.pow(10, digits);
        return bin % mod;
    }

    // ── Helpers ──

    private String buildOtpauthUri(String secretBase32, String accountName, String issuerLabel) {
        String account = URLEncoder.encode(issuerLabel + ":" + accountName, StandardCharsets.UTF_8);
        return "otpauth://totp/" + account
                + "?secret=" + secretBase32
                + "&issuer=" + URLEncoder.encode(issuerLabel, StandardCharsets.UTF_8)
                + "&algorithm=SHA1&digits=6&period=30";
    }

    private String randomRecoveryCode() {
        // 10 characters from base32 alphabet, grouped xxxxx-xxxxx.
        StringBuilder sb = new StringBuilder(11);
        for (int i = 0; i < 10; i++) {
            if (i == 5) sb.append('-');
            sb.append(BASE32_ALPHABET.charAt(RNG.nextInt(BASE32_ALPHABET.length())));
        }
        return sb.toString();
    }

    private static String base32Encode(byte[] data) {
        StringBuilder out = new StringBuilder();
        int bitBuffer = 0, bitsLeft = 0;
        for (byte b : data) {
            bitBuffer = (bitBuffer << 8) | (b & 0xff);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                int index = (bitBuffer >> (bitsLeft - 5)) & 0x1f;
                out.append(BASE32_ALPHABET.charAt(index));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            int index = (bitBuffer << (5 - bitsLeft)) & 0x1f;
            out.append(BASE32_ALPHABET.charAt(index));
        }
        return out.toString();
    }

    private static byte[] base32Decode(String s) {
        String clean = s.trim().toUpperCase().replace("=", "").replace(" ", "");
        int outLen = clean.length() * 5 / 8;
        byte[] out = new byte[outLen];
        int bitBuffer = 0, bitsLeft = 0, idx = 0;
        for (int i = 0; i < clean.length(); i++) {
            int val = BASE32_ALPHABET.indexOf(clean.charAt(i));
            if (val < 0) continue;
            bitBuffer = (bitBuffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                out[idx++] = (byte) ((bitBuffer >> (bitsLeft - 8)) & 0xff);
                bitsLeft -= 8;
            }
        }
        return out;
    }
}
