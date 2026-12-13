package com.qms.module.security.webauthn.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_webauthn_credential")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class WebAuthnCredential extends BaseEntity {

    @Column(name = "user_id", nullable = false) private Long userId;

    @Column(name = "credential_id", nullable = false, unique = true, length = 400) private String credentialId;
    @Column(name = "public_key",     nullable = false, columnDefinition = "TEXT")   private String publicKey;

    @Column(name = "sign_count", nullable = false) @Builder.Default
    private Long signCount = 0L;

    @Column(name = "aaguid", length = 80)         private String aaguid;
    @Column(name = "attestation_fmt", length = 40) private String attestationFmt;
    @Column(name = "transports", length = 200)     private String transports;
    @Column(name = "label", length = 120)          private String label;

    @Column(name = "last_used_at")                 private LocalDateTime lastUsedAt;

    @Column(name = "disabled", nullable = false) @Builder.Default
    private boolean disabled = false;
}
