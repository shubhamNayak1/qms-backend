package com.qms.module.notification.service;

import com.qms.common.product.Products;
import com.qms.common.crypto.SecretBox;
import com.qms.common.exception.AppException;
import com.qms.module.notification.entity.SmtpConfig;
import com.qms.module.notification.repository.SmtpConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Properties;

/**
 * Phase 4 Stage 8L — admin service for the SMTP relay config.
 *
 * Responsibilities:
 *   - Load / upsert the single-row configuration.
 *   - Never leak the decrypted password — the DTO exposes a boolean
 *     "has password" flag so the admin UI can tell whether a value
 *     is stored without exposing it.
 *   - testSend(to, message) — build a transient {@link JavaMailSenderImpl}
 *     from the stored config and dispatch one plain email. Last-test
 *     timestamp + outcome are persisted so the UI shows the most
 *     recent verification at a glance.
 *
 * The main runtime mailer ({@link com.qms.module.notification.sender.SmtpEmailSender})
 * still reads application.yml; a follow-up batch wires it to this row
 * at runtime once the admin surface has proven stable.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SmtpConfigService {

    private final SmtpConfigRepository repository;
    private final SecretBox            secretBox;
    private final Products products;

    @Transactional(readOnly = true)
    public SmtpConfig get() {
        return repository.findAll().stream().findFirst().orElse(null);
    }

    public boolean secretBoxAvailable() {
        return secretBox.isAvailable();
    }

    /**
     * Upsert. {@code newPasswordPlain} is optional — null / blank
     * keeps the existing ciphertext. Explicit empty string ("") is
     * interpreted as "clear the password".
     */
    @Transactional
    public SmtpConfig save(SmtpConfig input, String newPasswordPlain) {
        SmtpConfig row = get();
        if (row == null) row = new SmtpConfig();

        row.setHost(nz(input.getHost()));
        row.setPort(input.getPort());
        row.setUsername(nz(input.getUsername()));
        row.setFromAddress(nz(input.getFromAddress()));
        row.setFromName(nz(input.getFromName()));
        if (input.getUseAuth()     != null) row.setUseAuth(input.getUseAuth());
        if (input.getUseStarttls() != null) row.setUseStarttls(input.getUseStarttls());
        if (input.getUseSsl()      != null) row.setUseSsl(input.getUseSsl());
        if (input.getIsActive()    != null) row.setIsActive(input.getIsActive());

        if (newPasswordPlain != null) {
            if (newPasswordPlain.isEmpty()) {
                row.setPasswordEnc(null);
            } else {
                if (!secretBox.isAvailable()) {
                    throw AppException.badRequest(
                            "Cannot save SMTP password: QMS_SECRET_KEY is not configured on the server.");
                }
                row.setPasswordEnc(secretBox.encrypt(newPasswordPlain));
            }
        }

        row.setUpdatedAt(LocalDateTime.now());
        row.setUpdatedBy(currentUsername());
        return repository.save(row);
    }

    /** Dispatches one plain-text email using the saved config. */
    @Transactional
    public String testSend(String to, String messageBody) {
        if (to == null || to.isBlank()) throw AppException.badRequest("'to' is required.");
        SmtpConfig row = get();
        if (row == null || row.getHost() == null || row.getHost().isBlank()) {
            throw AppException.badRequest("SMTP config is not saved yet.");
        }
        String plainPassword = secretBox.decrypt(row.getPasswordEnc());

        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setHost(row.getHost());
        if (row.getPort() != null) s.setPort(row.getPort());
        s.setUsername(row.getUsername());
        s.setPassword(plainPassword);
        s.setDefaultEncoding(StandardCharsets.UTF_8.name());

        Properties p = s.getJavaMailProperties();
        p.put("mail.transport.protocol", "smtp");
        p.put("mail.smtp.auth",         Boolean.toString(Boolean.TRUE.equals(row.getUseAuth())));
        p.put("mail.smtp.starttls.enable", Boolean.toString(Boolean.TRUE.equals(row.getUseStarttls())));
        if (Boolean.TRUE.equals(row.getUseSsl())) {
            p.put("mail.smtp.ssl.enable", "true");
        }
        p.put("mail.smtp.connectiontimeout", "7000");
        p.put("mail.smtp.timeout",          "7000");
        p.put("mail.smtp.writetimeout",     "7000");

        String outcome;
        try {
            MimeMessage msg = s.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(msg, false, StandardCharsets.UTF_8.name());
            String from = (row.getFromAddress() != null && !row.getFromAddress().isBlank())
                    ? row.getFromAddress()
                    : row.getUsername();
            h.setFrom(from, row.getFromName() != null ? row.getFromName() : products.appName());
            h.setTo(to);
            h.setSubject("[" + products.appName() + "] SMTP test");
            h.setText(messageBody == null || messageBody.isBlank()
                    ? "This is an SMTP connectivity test from the " + products.appName() + " admin console."
                    : messageBody);
            s.send(msg);
            outcome = "OK — sent to " + to;
        } catch (Exception e) {
            outcome = "FAILED — " + e.getClass().getSimpleName() + ": "
                    + (e.getMessage() == null ? "unknown" : e.getMessage());
            log.warn("SMTP test-send failed: {}", outcome);
        }
        if (outcome.length() > 400) outcome = outcome.substring(0, 400);

        row.setLastTestAt(LocalDateTime.now());
        row.setLastTestResult(outcome);
        repository.save(row);
        return outcome;
    }

    private static String nz(String s) { return s == null ? null : s.trim(); }

    private String currentUsername() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getName() != null ? a.getName() : "SYSTEM";
    }
}
