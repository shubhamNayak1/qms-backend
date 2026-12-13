package com.qms.module.notification.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Block #18 — mute / snooze a specific event code, either per user or
 * dept-wide. scope + scope_id + event_code is UNIQUE.
 */
@Entity
@Table(name = "notification_prefs",
       indexes = @Index(name = "idx_prefs_scope", columnList = "scope,scope_id"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class NotificationPref extends BaseEntity {

    public enum Scope { USER, DEPT }

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 10)
    private Scope scope;

    @Column(name = "scope_id", nullable = false)
    private Long scopeId;

    @Column(name = "event_code", nullable = false, length = 80)
    private String eventCode;

    @Column(name = "muted", nullable = false)
    @Builder.Default
    private boolean muted = false;

    @Column(name = "snoozed_until")
    private LocalDateTime snoozedUntil;
}
