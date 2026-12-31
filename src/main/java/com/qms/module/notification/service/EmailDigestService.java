package com.qms.module.notification.service;

import com.qms.common.product.Products;
import com.qms.module.notification.entity.EmailDeliveryLog;
import com.qms.module.notification.entity.EmailDeliveryLog.Outcome;
import com.qms.module.notification.entity.EmailDigestQueueEntry;
import com.qms.module.notification.entity.UserDigestPref;
import com.qms.module.notification.entity.UserDigestPref.Frequency;
import com.qms.module.notification.repository.EmailDeliveryLogRepository;
import com.qms.module.notification.repository.EmailDigestQueueRepository;
import com.qms.module.notification.repository.UserDigestPrefRepository;
import com.qms.module.notification.sender.EmailSendException;
import com.qms.module.notification.sender.EmailSender;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 4 Stage 8M — email-digest buffering and flush.
 *
 * Two sides to this:
 *
 *   - {@link #queue(User, String, String, String, String)} is called by
 *     EmailNotificationService whenever the recipient has a DAILY or
 *     WEEKLY preference. One row per event; we keep the rendered subject
 *     and bodies so the flush doesn't need to re-render a template that
 *     may have changed by then.
 *
 *   - {@link #flushDaily()} and {@link #flushWeekly()} are scheduled
 *     jobs (08:00 Asia/Kolkata every day / Monday) that drain the
 *     pending rows for every user on that cadence into a single
 *     composite email per user, stamp sent_at, and audit each dispatch
 *     in the delivery log.
 *
 * Flush idempotency comes from the sent_at column: a run picks only
 * {@code sent_at IS NULL} rows, stamps them under the composite email's
 * send transaction. If send fails, the rows stay pending and the next
 * run retries.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailDigestService {

    private final EmailDigestQueueRepository queueRepo;
    private final UserDigestPrefRepository   prefRepo;
    private final EmailDeliveryLogRepository deliveryLog;
    private final UserRepository             userRepo;
    private final Products                   products;
    private final EmailSender                sender;

    @Value("${qms.email.app-name:#{@products.appName()}}")
    private String appName;

    public Frequency frequencyFor(Long userId) {
        if (userId == null) return Frequency.IMMEDIATE;
        return prefRepo.findById(userId)
                .map(UserDigestPref::getFrequency)
                .orElse(Frequency.IMMEDIATE);
    }

    @Transactional
    public UserDigestPref setFrequency(Long userId, Frequency f) {
        UserDigestPref row = prefRepo.findById(userId).orElseGet(() -> {
            UserDigestPref p = new UserDigestPref();
            p.setUserId(userId);
            return p;
        });
        row.setFrequency(f == null ? Frequency.IMMEDIATE : f);
        return prefRepo.save(row);
    }

    /** Called by EmailNotificationService when the user has a DAILY/WEEKLY cadence. */
    @Transactional
    public void queue(User recipient, String templateCode, String subject,
                      String htmlBody, String plainBody) {
        EmailDigestQueueEntry e = EmailDigestQueueEntry.builder()
                .userId(recipient.getId())
                .recipientEmail(recipient.getEmail())
                .templateCode(templateCode)
                .subject(subject)
                .htmlBody(htmlBody)
                .plainBody(plainBody)
                .queuedAt(LocalDateTime.now())
                .build();
        queueRepo.save(e);
    }

    /** 08:00 Asia/Kolkata every day. Picks all DAILY users and flushes. */
    @Scheduled(cron = "0 0 8 * * *", zone = "Asia/Kolkata")
    public void flushDaily() {
        flushCadence(Frequency.DAILY);
    }

    /** 08:00 Asia/Kolkata every Monday. Picks all WEEKLY users and flushes. */
    @Scheduled(cron = "0 0 8 * * MON", zone = "Asia/Kolkata")
    public void flushWeekly() {
        flushCadence(Frequency.WEEKLY);
    }

    @Transactional
    protected void flushCadence(Frequency cadence) {
        if (!sender.available()) return;   // what is queued waits for a mail server
        List<UserDigestPref> users = prefRepo.findAllByFrequency(cadence);
        if (users.isEmpty()) return;
        log.info("Digest flush {} — {} user(s)", cadence, users.size());
        for (UserDigestPref p : users) {
            try { flushForUser(p.getUserId(), cadence); }
            catch (Exception ex) {
                log.warn("Digest flush failed for user {}: {}", p.getUserId(), ex.toString());
            }
        }
    }

    private void flushForUser(Long userId, Frequency cadence) {
        List<EmailDigestQueueEntry> pending =
                queueRepo.findAllByUserIdAndSentAtIsNullOrderByQueuedAtAsc(userId).stream()
                        .filter(e -> products.hasArea(e.getTemplateCode())).toList();
        if (pending.isEmpty()) return;

        User user = userRepo.findById(userId).orElse(null);
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
            log.warn("Digest flush skipped — user {} has no email", userId);
            return;
        }

        String subject = String.format("[%s] Your %s digest — %d update(s)",
                appName,
                cadence == Frequency.WEEKLY ? "weekly" : "daily",
                pending.size());

        StringBuilder html  = new StringBuilder();
        StringBuilder plain = new StringBuilder();
        html.append("<p>Hi,</p><p>You have ").append(pending.size())
            .append(" new update(s) since your last digest.</p><hr/>");
        plain.append("Hi,\n\nYou have ").append(pending.size())
             .append(" new update(s) since your last digest.\n\n---\n\n");
        for (EmailDigestQueueEntry e : pending) {
            html.append("<h4>").append(escape(e.getSubject())).append("</h4>");
            html.append(e.getHtmlBody() == null ? "" : e.getHtmlBody());
            html.append("<hr/>");
            plain.append(e.getSubject()).append("\n");
            if (e.getPlainBody() != null) plain.append(e.getPlainBody()).append("\n");
            plain.append("----\n");
        }
        html.append("<p>— ").append(escape(appName)).append("</p>");
        plain.append("\n— ").append(appName).append("\n");

        String errorMessage;
        Outcome outcome;
        try {
            sender.send(user.getEmail(), subject, html.toString(), plain.toString());
            outcome = Outcome.SENT;
            errorMessage = null;
            LocalDateTime now = LocalDateTime.now();
            for (EmailDigestQueueEntry e : pending) { e.setSentAt(now); }
            queueRepo.saveAll(pending);
        } catch (EmailSendException ex) {
            outcome = Outcome.FAILED;
            errorMessage = ex.getMessage();
            log.warn("Digest send failed for {}: {}", user.getEmail(), errorMessage);
        }

        deliveryLog.save(EmailDeliveryLog.builder()
                .templateCode("DIGEST_" + cadence.name())
                .recipient(user.getEmail())
                .recipientUserId(user.getId())
                .subject(subject)
                .outcome(outcome)
                .errorMessage(errorMessage)
                .transport(sender.transport())
                .build());
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
