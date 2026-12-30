package com.qms.module.notification.sender;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/** Stands in while no mail server is set: nothing is sent, and the delivery log says so. */
@Component
@ConditionalOnMissingBean(name = "smtpEmailSender")
public class NoEmailSender implements EmailSender {

    @Override public boolean available() { return false; }

    @Override
    public void send(String to, String subject, String htmlBody, String plainBody) {
        throw new EmailSendException("No mail server is set");
    }

    @Override public String transport() { return "NOOP"; }
}
