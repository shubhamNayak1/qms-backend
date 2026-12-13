package com.qms.module.notification.sender;

/**
 * Phase 4 Stage 6A — pluggable mail transport.
 *
 * Two implementations ship here:
 *   SmtpEmailSender    active when {@code qms.email.smtp.host} is set
 *   ConsoleEmailSender fallback @ConditionalOnMissingBean (local dev, demo)
 *
 * Implementations throw {@link EmailSendException} on hard failure so
 * NotificationService can record the error in {@code qms_email_delivery_log}
 * and decide whether to retry.
 */
public interface EmailSender {

    /**
     * Dispatch a rendered email.
     *
     * @param to            recipient address
     * @param subject       rendered subject line
     * @param htmlBody      rendered HTML body (may be null → plain only)
     * @param plainBody     rendered plain-text alternative (may be null)
     */
    void send(String to, String subject, String htmlBody, String plainBody) throws EmailSendException;

    /** Which transport backs this sender — surfaces in the delivery log. */
    String transport();
}
