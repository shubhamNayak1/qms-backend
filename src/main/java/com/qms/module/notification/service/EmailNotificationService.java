package com.qms.module.notification.service;

import com.qms.module.notification.entity.EmailDeliveryLog;
import com.qms.module.notification.entity.EmailDeliveryLog.Outcome;
import com.qms.module.notification.repository.EmailDeliveryLogRepository;
import com.qms.module.notification.repository.UserNotifyPrefRepository;
import com.qms.module.notification.sender.EmailSendException;
import com.qms.module.notification.sender.EmailSender;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

/**
 * Phase 4 Stage 6A — the single outbound-email façade.
 *
 * Distinct from {@link NotificationService} (which aggregates in-app
 * notification items for the bell icon). Callers do:
 *
 *   emails.notifyUser("PASSWORD_EXPIRING", user, Map.of(
 *         "daysLeft",    "5",
 *         "expiryDate",  "2026-12-20"));
 *
 * This bean handles the rest:
 *   1. Resolves the user's preference for that event code — a row with
 *      enabled=FALSE opts the user out; missing row defaults to enabled.
 *   2. Renders the template via {@link EmailTemplateService} (block #17).
 *   3. Dispatches via the auto-wired {@link EmailSender} (SMTP when
 *      configured; skipped otherwise).
 *   4. Writes an audit row to {@code qms_email_delivery_log} on every
 *      attempt — SENT / FAILED / SKIPPED_*.
 *
 * Standing variables (appName + base URLs) are merged in automatically so
 * every call site just passes the event-specific extras.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationService {

    private final EmailTemplateService         templates;
    private final EmailDeliveryLogRepository   deliveryLog;
    private final UserNotifyPrefRepository     prefs;
    private final EmailSender                  sender;
    // Phase 4 Stage 8M — per-user digest cadence. Immediate (default) sends
    // now; daily / weekly queue instead and the scheduler flushes.
    private final EmailDigestService           digest;

    @Value("${qms.email.app-name:#{@products.appName()}}")
    private String appName;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    /**
     * Resolve preferences + render template + send + audit, in that order.
     * Never throws — all failures write a FAILED delivery log row and
     * return the audit entry so the caller can surface it if desired.
     */
    @Transactional
    public EmailDeliveryLog notifyUser(String templateCode, User recipient, Map<String, Object> vars) {
        if (recipient == null || recipient.getEmail() == null || recipient.getEmail().isBlank()) {
            return logRow(templateCode, recipient, null,
                    Outcome.SKIPPED_NO_RECIPIENT, null, sender.transport());
        }
        if (!sender.available()) {
            return logRow(templateCode, recipient, null,
                    Outcome.SKIPPED_NO_SERVER, null, sender.transport());
        }
        if (isOptedOut(recipient.getId(), templateCode)) {
            return logRow(templateCode, recipient, null,
                    Outcome.SKIPPED_DISABLED, null, sender.transport());
        }

        Map<String, Object> merged = withStandardVars(recipient, vars);
        EmailTemplateService.Rendered r;
        try {
            r = templates.render(templateCode, merged);
        } catch (Exception ex) {
            log.warn("Template render failed for {}: {}", templateCode, ex.getMessage());
            return logRow(templateCode, recipient, null,
                    Outcome.FAILED, "template: " + ex.getMessage(), sender.transport());
        }

        // Phase 4 Stage 8M — if the user is on a DAILY/WEEKLY digest,
        // buffer this rendered message instead of sending now. The audit
        // row still reflects the decision so the admin log shows one
        // SKIPPED_DIGEST per deferred event + one SENT per flush.
        var cadence = digest.frequencyFor(recipient.getId());
        if (cadence != com.qms.module.notification.entity.UserDigestPref.Frequency.IMMEDIATE) {
            digest.queue(recipient, templateCode, r.subject(), r.html(), r.plain());
            return logRow(templateCode, recipient, r.subject(),
                    Outcome.SKIPPED_DIGEST, null, sender.transport());
        }

        try {
            sender.send(recipient.getEmail(), r.subject(), r.html(), r.plain());
            return logRow(templateCode, recipient, r.subject(),
                    Outcome.SENT, null, sender.transport());
        } catch (EmailSendException ex) {
            log.warn("Send failed for {} → {}: {}", templateCode, recipient.getEmail(), ex.getMessage());
            return logRow(templateCode, recipient, r.subject(),
                    Outcome.FAILED, ex.getMessage(), sender.transport());
        }
    }

    // helpers ───────────────────────────────────────────────

    private boolean isOptedOut(Long userId, String eventCode) {
        if (userId == null) return false;
        return prefs.findByUserIdAndEventCodeAndIsDeletedFalse(userId, eventCode)
                .map(p -> !p.isEnabled())
                .orElse(false);
    }

    private Map<String, Object> withStandardVars(User u, Map<String, Object> vars) {
        Map<String, Object> out = new HashMap<>(vars == null ? Map.of() : vars);
        out.putIfAbsent("appName",           appName);
        out.putIfAbsent("baseUrl",           baseUrl);
        out.putIfAbsent("userName",          displayName(u));
        out.putIfAbsent("changePasswordUrl", baseUrl + "/change-password");
        out.putIfAbsent("manageDevicesUrl",  baseUrl + "/profile/devices");
        return out;
    }

    private static String displayName(User u) {
        String f = u.getFirstName();
        String l = u.getLastName();
        if (f != null && !f.isBlank() && l != null && !l.isBlank()) return (f + " " + l).trim();
        if (u.getUsername() != null && !u.getUsername().isBlank()) return u.getUsername();
        return "there";
    }

    private EmailDeliveryLog logRow(String code, User recipient, String subject,
                                     Outcome outcome, String error, String transport) {
        EmailDeliveryLog row = EmailDeliveryLog.builder()
                .templateCode(code)
                .recipient(recipient == null ? "" : (recipient.getEmail() == null ? "" : recipient.getEmail()))
                .recipientUserId(recipient == null ? null : recipient.getId())
                .subject(subject)
                .outcome(outcome)
                .errorMessage(error)
                .transport(transport == null ? "NOOP" : transport)
                .build();
        return deliveryLog.save(row);
    }
}
