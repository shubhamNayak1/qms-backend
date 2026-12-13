package com.qms.module.security.device.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_known_device",
       uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "device_fingerprint"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class KnownDevice extends BaseEntity {

    @Column(name = "user_id",            nullable = false)             private Long   userId;
    @Column(name = "device_fingerprint", nullable = false, length = 80) private String deviceFingerprint;

    @Column(name = "user_agent", length = 400) private String userAgent;
    @Column(name = "ip_subnet",  length = 45)  private String ipSubnet;
    @Column(name = "label",      length = 160) private String label;

    @Column(name = "first_seen_at", nullable = false) private LocalDateTime firstSeenAt;
    @Column(name = "last_seen_at",  nullable = false) private LocalDateTime lastSeenAt;
    @Column(name = "login_count",   nullable = false) @Builder.Default private Long loginCount = 1L;

    @Column(name = "trusted", nullable = false) @Builder.Default private boolean trusted = false;
}
