package com.qms.module.notification.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8M — one row per deferred notification waiting for
 * its owner's next digest flush.
 */
@Entity
@Table(name = "qms_email_digest_queue")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EmailDigestQueueEntry {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "recipient_email", nullable = false, length = 255)
    private String recipientEmail;

    @Column(name = "template_code", nullable = false, length = 80)
    private String templateCode;

    @Column(name = "subject", nullable = false, length = 255)
    private String subject;

    @Column(name = "html_body", nullable = false, columnDefinition = "TEXT")
    private String htmlBody;

    @Column(name = "plain_body", columnDefinition = "TEXT")
    private String plainBody;

    @Column(name = "queued_at", nullable = false)
    private LocalDateTime queuedAt;

    /** Null while pending; set once the digest email is dispatched. */
    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @PrePersist
    void onCreate() { if (queuedAt == null) queuedAt = LocalDateTime.now(); }
}
