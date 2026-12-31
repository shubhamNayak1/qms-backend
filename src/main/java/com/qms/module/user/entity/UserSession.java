package com.qms.module.user.entity;

import com.qms.common.base.BaseEntity;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Block #25 — one row per interactive user session.
 * Note the created_at_ts column rather than reusing BaseEntity.createdAt,
 * because that field is already indexed for audit purposes and our
 * "sessions in the last N minutes" queries want a dedicated column.
 */
@Entity
@Table(name = "user_sessions")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserSession extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @JsonIgnore
    @Column(name = "session_key", nullable = false, unique = true, length = 80)
    private String sessionKey;

    /** The one refresh token of this session that may still be used. */
    @JsonIgnore
    @Column(name = "refresh_key", length = 80)
    private String refreshKey;

    @Column(name = "device_label", length = 120)
    private String deviceLabel;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Column(name = "created_at_ts", nullable = false)
    private LocalDateTime createdAtTs;

    @Column(name = "last_seen_at", nullable = false)
    private LocalDateTime lastSeenAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "revoked_reason", length = 80)
    private String revokedReason;
}
