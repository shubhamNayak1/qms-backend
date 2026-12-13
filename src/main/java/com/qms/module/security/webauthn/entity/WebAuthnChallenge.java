package com.qms.module.security.webauthn.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_webauthn_challenge")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class WebAuthnChallenge extends BaseEntity {

    public enum Purpose { REGISTER, AUTHENTICATE, ESIGN }

    @Column(name = "user_id", nullable = false) private Long userId;

    @Column(name = "challenge", nullable = false, unique = true, length = 200) private String challenge;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 20)
    private Purpose purpose;

    @Column(name = "tie_to_record_type", length = 30) private String tieToRecordType;
    @Column(name = "tie_to_record_id")                private Long   tieToRecordId;

    @Column(name = "issued_at",  nullable = false) private LocalDateTime issuedAt;
    @Column(name = "expires_at", nullable = false) private LocalDateTime expiresAt;

    @Column(name = "consumed", nullable = false) @Builder.Default
    private boolean consumed = false;
}
