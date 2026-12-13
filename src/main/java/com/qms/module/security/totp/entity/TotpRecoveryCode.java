package com.qms.module.security.totp.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_totp_recovery_code")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class TotpRecoveryCode extends BaseEntity {

    @Column(name = "credential_id", nullable = false) private Long credentialId;

    @Column(name = "code_hash",   nullable = false, length = 100) private String        codeHash;
    @Column(name = "consumed_at")                                  private LocalDateTime consumedAt;
}
