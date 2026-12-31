package com.qms.module.notification.sender;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Real SMTP transport using Spring's JavaMailSender. Active when
 * {@code qms.email.smtp.host} is configured; otherwise
 * {@link NoEmailSender} wins via @ConditionalOnMissingBean.
 *
 * Sends multipart/alternative (HTML + plain text) when both bodies
 * are supplied so recipient-side clients that strip HTML still get a
 * readable message. The From address is {@code qms.email.from} — must be
 * a verified sender for the configured SMTP relay.
 */
@Slf4j
@Component("smtpEmailSender")
@ConditionalOnProperty(name = "qms.email.smtp.host")
@RequiredArgsConstructor
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mailSender;

    @Value("${qms.email.from:no-reply@baserastech.com}")
    private String fromAddress;

    @Value("${qms.email.from-name:#{@products.appName()}}")
    private String fromName;

    @Override
    public void send(String to, String subject, String htmlBody, String plainBody) {
        try {
            MimeMessage msg = mailSender.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(msg, true, StandardCharsets.UTF_8.name());
            h.setFrom(fromAddress, fromName);
            h.setTo(to);
            h.setSubject(subject);
            if (htmlBody != null && plainBody != null) {
                h.setText(plainBody, htmlBody);
            } else if (htmlBody != null) {
                h.setText(htmlBody, true);
            } else {
                h.setText(plainBody == null ? "" : plainBody, false);
            }
            mailSender.send(msg);
            log.debug("SMTP delivered to {} — subject={}", to, subject);
        } catch (Exception ex) {
            throw new EmailSendException("SMTP send failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public String transport() { return "SMTP"; }
}
