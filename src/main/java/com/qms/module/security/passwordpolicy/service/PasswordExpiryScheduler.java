package com.qms.module.security.passwordpolicy.service;

import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.security.settings.service.SecuritySettingsService;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Phase 4 Stage 3E — Daily password-expiry alert sweep.
 *
 * Runs at 06:00 app timezone every day. For each active user:
 *   - computes days-since-password-change from
 *     User.passwordChangedAt (if null, treats createdAt as the
 *     baseline).
 *   - "will expire in N days" = passwordExpiryDays -
 *     daysSinceChange.
 *   - when 0 < willExpireIn <= passwordExpiryWarnDays, writes
 *     a RecordChangeLog entry recordType=USER_SECURITY,
 *     field=password_expiring, newValue="N days left". The entry
 *     is idempotent per day because we check for an existing
 *     entry today before writing a duplicate.
 *   - when willExpireIn <= 0 and mustChangePassword isn't already
 *     set, flips User.mustChangePassword = true so the user is
 *     forced to rotate on next login.
 *
 * Email dispatch is deliberately not wired here because SMTP
 * wiring is a later stage. The audit rows are the durable signal
 * an emailer will consume once it exists.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordExpiryScheduler {

    private final UserRepository            userRepo;
    private final SecuritySettingsService   settings;
    private final RecordChangeLogService    changeLog;
    private final EmailNotificationService  notifications;

    @Scheduled(cron = "0 0 6 * * *", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void sweep() {
        int expiryDays = settings.getInt(SecuritySettingsService.K_PASSWORD_EXPIRY_DAYS);
        int warnDays   = settings.getInt(SecuritySettingsService.K_PASSWORD_WARN_DAYS);

        List<User> users = userRepo.findAll();
        int warned = 0, forcedToChange = 0;
        LocalDate today = LocalDate.now();

        for (User u : users) {
            if (Boolean.TRUE.equals(u.getIsDeleted())) continue;
            LocalDateTime anchor = u.getPasswordChangedAt() != null ? u.getPasswordChangedAt() : u.getCreatedAt();
            if (anchor == null) continue;

            long daysSince = ChronoUnit.DAYS.between(anchor.toLocalDate(), today);
            long willExpireIn = expiryDays - daysSince;

            if (willExpireIn <= 0 && !Boolean.TRUE.equals(u.getMustChangePassword())) {
                u.setMustChangePassword(true);
                userRepo.save(u);
                forcedToChange++;
                changeLog.logOne("USER_SECURITY", u.getId(), null,
                        "password_expired", "Password expired",
                        null, String.valueOf(daysSince) + " days since last change",
                        RecordChangeLog.ChangeKind.STATUS,
                        "Password expiry forced",
                        null);
                notifications.notifyUser("PASSWORD_EXPIRED", u, java.util.Map.of());
            } else if (willExpireIn > 0 && willExpireIn <= warnDays) {
                // Idempotent per day — logOne is cheap but daily log spam is
                // worse. A simple read before write keeps the audit tab clean.
                boolean alreadyWarnedToday = changeLog.listFor("USER_SECURITY", u.getId()).stream()
                        .anyMatch(r -> "password_expiring".equals(r.getFieldKey())
                                && r.getChangedAt() != null
                                && r.getChangedAt().toLocalDate().equals(today));
                if (alreadyWarnedToday) continue;
                changeLog.logOne("USER_SECURITY", u.getId(), null,
                        "password_expiring", "Password expiring",
                        null, willExpireIn + " days remaining",
                        RecordChangeLog.ChangeKind.STATUS,
                        "Password expiry reminder",
                        null);
                notifications.notifyUser("PASSWORD_EXPIRING", u, java.util.Map.of(
                        "daysLeft",    String.valueOf(willExpireIn),
                        "expiryDate",  anchor.toLocalDate().plusDays(expiryDays).toString()));
                warned++;
            }
        }
        log.info("Password expiry sweep: warned={}, forcedToChange={}, total users scanned={}",
                warned, forcedToChange, users.size());
    }
}
