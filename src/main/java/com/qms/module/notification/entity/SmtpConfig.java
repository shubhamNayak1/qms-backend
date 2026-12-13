package com.qms.module.notification.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8L — SMTP relay configuration (admin-editable).
 * Single-row table — id 1 is the live config.
 */
@Entity
@Table(name = "qms_smtp_config")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SmtpConfig {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "host",     length = 255) private String host;
    @Column(name = "port")                   private Integer port;
    @Column(name = "username", length = 255) private String username;

    /** AES-GCM ciphertext (base64). Never serialised directly. */
    @Column(name = "password_enc", columnDefinition = "TEXT")
    private String passwordEnc;

    @Column(name = "from_address", length = 255) private String fromAddress;
    @Column(name = "from_name",    length = 255) private String fromName;

    @Column(name = "use_auth",     nullable = false)
    @Builder.Default private Boolean useAuth     = Boolean.TRUE;

    @Column(name = "use_starttls", nullable = false)
    @Builder.Default private Boolean useStarttls = Boolean.TRUE;

    @Column(name = "use_ssl",      nullable = false)
    @Builder.Default private Boolean useSsl      = Boolean.FALSE;

    @Column(name = "is_active", nullable = false)
    @Builder.Default private Boolean isActive = Boolean.FALSE;

    @Column(name = "last_test_at")                    private LocalDateTime lastTestAt;
    @Column(name = "last_test_result", length = 400)  private String        lastTestResult;

    @Column(name = "updated_at")      private LocalDateTime updatedAt;
    @Column(name = "updated_by",
            length = 150)             private String        updatedBy;

    @PreUpdate private void onUpdate() { updatedAt = LocalDateTime.now(); }
}
