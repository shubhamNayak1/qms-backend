package com.qms.module.notification.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * Block #17 — externalised email template. HTML body carries {{var}}
 * placeholders that the (future) EmailSender replaces at send time.
 */
@Entity
@Table(name = "email_templates")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EmailTemplate extends BaseEntity {

    @Column(name = "code", nullable = false, length = 80, unique = true)
    private String code;

    @Column(name = "display_name", nullable = false, length = 160)
    private String displayName;

    @Column(name = "subject", nullable = false, length = 255)
    private String subject;

    @Column(name = "html_body", nullable = false, columnDefinition = "TEXT")
    private String htmlBody;

    @Column(name = "plain_body", columnDefinition = "TEXT")
    private String plainBody;

    /** Comma-separated placeholder names shown in the admin editor. */
    @Column(name = "variables", columnDefinition = "TEXT")
    private String variables;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;
}
