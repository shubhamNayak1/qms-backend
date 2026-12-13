package com.qms.module.notification.sender;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Fallback transport when no real SMTP sender is on the classpath — logs the
 * subject + a trimmed body to the standard logger and records SENT. Used in
 * local dev and the demo environment so flows that depend on "an email was
 * sent" don't break without a mail server.
 */
@Slf4j
@Component
@ConditionalOnMissingBean(name = "smtpEmailSender")
public class ConsoleEmailSender implements EmailSender {

    @Override
    public void send(String to, String subject, String htmlBody, String plainBody) {
        String body = plainBody != null ? plainBody : (htmlBody != null ? htmlBody : "");
        if (body.length() > 400) body = body.substring(0, 400) + "…";
        log.info("[EMAIL · console] to={} | subject={} | body={}", to, subject, body);
    }

    @Override
    public String transport() { return "CONSOLE"; }
}
