package com.qms.module.notification.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_email_delivery_log")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EmailDeliveryLog {

    public enum Outcome { SENT, FAILED, SKIPPED_DISABLED, SKIPPED_NO_RECIPIENT, SKIPPED_NO_SERVER, SKIPPED_DIGEST }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "template_code",     nullable = false, length = 80)  private String templateCode;
    @Column(name = "recipient",         nullable = false, length = 255) private String recipient;
    @Column(name = "recipient_user_id")                                 private Long   recipientUserId;
    @Column(name = "subject",           length = 255)                   private String subject;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private Outcome outcome;

    @Column(name = "error_message", columnDefinition = "TEXT") private String errorMessage;
    @Column(name = "transport",     nullable = false, length = 20) private String transport;

    @Column(name = "dispatched_at", nullable = false)
    @Builder.Default
    private LocalDateTime dispatchedAt = LocalDateTime.now();
}
