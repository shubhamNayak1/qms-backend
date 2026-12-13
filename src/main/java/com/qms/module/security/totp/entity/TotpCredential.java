package com.qms.module.security.totp.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_totp_credential",
       uniqueConstraints = @UniqueConstraint(columnNames = "user_id"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class TotpCredential extends BaseEntity {

    @Column(name = "user_id", nullable = false) private Long userId;

    @Column(name = "secret_base32",   nullable = false, length = 64) private String secretBase32;
    @Column(name = "digits",          nullable = false) @Builder.Default private Integer digits        = 6;
    @Column(name = "period_seconds",  nullable = false) @Builder.Default private Integer periodSeconds = 30;
    @Column(name = "algorithm",       nullable = false, length = 10) @Builder.Default private String algorithm = "SHA1";

    @Column(name = "confirmed", nullable = false) @Builder.Default private boolean confirmed = false;
    @Column(name = "disabled",  nullable = false) @Builder.Default private boolean disabled  = false;

    @Column(name = "confirmed_at")      private LocalDateTime confirmedAt;
    @Column(name = "last_used_at")      private LocalDateTime lastUsedAt;
    @Column(name = "last_used_window")  private Long          lastUsedWindow;
}
