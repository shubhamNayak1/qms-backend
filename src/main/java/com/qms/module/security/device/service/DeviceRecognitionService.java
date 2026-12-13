package com.qms.module.security.device.service;

import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.security.device.entity.KnownDevice;
import com.qms.module.security.device.repository.KnownDeviceRepository;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Phase 4 Stage 3C — Known-device recognition.
 *
 * Fingerprint =  SHA-256(user-agent + "|" + accept-language + "|" +
 *                        ip-subnet)
 *
 * where ip-subnet is the /24 of an IPv4 address (or /56 of an IPv6),
 * so a user roaming across their office network still fingerprints
 * the same but someone on a different network does not.
 *
 * On every successful login:
 *   - lookup (userId, fingerprint)
 *   - row exists: bump last_seen_at + login_count → known device
 *   - row missing: insert the row, write a RecordChangeLog entry
 *                  with recordType = "USER_SECURITY", change_kind
 *                  = STATUS so the entry lands in the admin "What
 *                  did this user do" view and (once SMTP wiring
 *                  lands under Stage 6) an alert email picks it up.
 *
 * Emailing is deliberately not wired here because SMTP wire-up is
 * a later stage; the audit row ensures no event is lost in the
 * meantime.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceRecognitionService {

    private final KnownDeviceRepository    deviceRepo;
    private final RecordChangeLogService   changeLog;
    private final EmailNotificationService notifications;
    private final UserRepository           userRepo;

    public record LoginFingerprint(String fingerprint, String ipSubnet, boolean isNewDevice) {}

    @Transactional
    public LoginFingerprint registerLogin(Long userId, String userAgent, String acceptLang, String remoteIp) {
        String subnet = subnetOf(remoteIp);
        String fp     = fingerprint(userAgent, acceptLang, subnet);

        Optional<KnownDevice> existing = deviceRepo.findByUserIdAndDeviceFingerprintAndIsDeletedFalse(userId, fp);
        LocalDateTime now = LocalDateTime.now();

        if (existing.isPresent()) {
            KnownDevice d = existing.get();
            d.setLastSeenAt(now);
            d.setLoginCount(d.getLoginCount() == null ? 1L : d.getLoginCount() + 1);
            deviceRepo.save(d);
            return new LoginFingerprint(fp, subnet, false);
        }

        KnownDevice fresh = KnownDevice.builder()
                .userId(userId)
                .deviceFingerprint(fp)
                .userAgent(truncate(userAgent, 400))
                .ipSubnet(subnet)
                .firstSeenAt(now)
                .lastSeenAt(now)
                .loginCount(1L)
                .trusted(false)
                .build();
        deviceRepo.save(fresh);

        changeLog.logOne("USER_SECURITY", userId, null,
                "new_device_sign_in", "New device sign-in",
                null,
                "UA=" + safe(userAgent) + " | subnet=" + subnet,
                RecordChangeLog.ChangeKind.STATUS,
                "New device signed in",
                null);
        // Phase 4 Stage 6A — fire the user-facing alert via NotificationService.
        // Transport = SMTP in prod when configured, Console otherwise; failure
        // writes a FAILED row to qms_email_delivery_log without throwing.
        userRepo.findById(userId).ifPresent(u -> notifications.notifyUser(
                "NEW_DEVICE_SIGN_IN", u,
                java.util.Map.of(
                        "signedAtIso", now.toString(),
                        "userAgent",   safe(userAgent),
                        "subnet",      subnet == null ? "" : subnet)));
        log.info("New device sign-in for user {} from subnet {} (UA: {})", userId, subnet, truncate(userAgent, 80));
        return new LoginFingerprint(fp, subnet, true);
    }

    @Transactional(readOnly = true)
    public List<KnownDevice> listFor(Long userId) {
        return deviceRepo.findAllByUserIdAndIsDeletedFalseOrderByLastSeenAtDesc(userId);
    }

    @Transactional
    public void setTrusted(Long userId, Long deviceId, boolean trusted) {
        KnownDevice d = deviceRepo.findById(deviceId).orElseThrow();
        if (!d.getUserId().equals(userId)) {
            throw new IllegalStateException("Device does not belong to the caller.");
        }
        d.setTrusted(trusted);
        deviceRepo.save(d);
    }

    @Transactional
    public void forget(Long userId, Long deviceId) {
        KnownDevice d = deviceRepo.findById(deviceId).orElseThrow();
        if (!d.getUserId().equals(userId)) {
            throw new IllegalStateException("Device does not belong to the caller.");
        }
        d.setIsDeleted(true);
        deviceRepo.save(d);
    }

    // ── Helpers ──

    private String fingerprint(String userAgent, String acceptLang, String subnet) {
        String blob = safe(userAgent) + "|" + safe(acceptLang) + "|" + safe(subnet);
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(blob.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h).substring(0, 32);  // 128 bits is enough identity for this fingerprint
        } catch (Exception e) {
            // SHA-256 always present on supported JVMs — if it isn't, let it blow up loud.
            throw new IllegalStateException(e);
        }
    }

    private String subnetOf(String ip) {
        if (ip == null || ip.isBlank()) return "unknown";
        String clean = ip.contains(",") ? ip.substring(0, ip.indexOf(',')).trim() : ip.trim();
        if (clean.contains(":")) {
            // IPv6 — /56 preserves the site prefix but drops the host identifier
            String[] parts = clean.split(":");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4 && i < parts.length; i++) {
                if (i > 0) sb.append(':');
                sb.append(parts[i]);
            }
            sb.append("::/56");
            return sb.toString();
        }
        int lastDot = clean.lastIndexOf('.');
        return lastDot < 0 ? clean : clean.substring(0, lastDot) + ".0/24";
    }

    private String safe(String s) { return s == null ? "" : s; }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
