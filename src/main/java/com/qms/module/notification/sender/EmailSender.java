package com.qms.module.notification.sender;

/**
 * Phase 4 Stage 6A — pluggable mail transport.
 *
 * Two implementations ship here:
 *   SmtpEmailSender    active when {@code qms.email.smtp.host} is set
 *   NoEmailSender      otherwise: emails are skipped
 *
 * Implementations throw {@link EmailSendException} on hard failure so
 * NotificationService can record the error in {@code qms_email_delivery_log}
 * and decide whether to retry.
 */
public interface EmailSender {

    /** False while no mail server is set. Callers then skip the email. */
    default boolean available() { return true; }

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
