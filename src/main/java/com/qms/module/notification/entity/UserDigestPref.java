package com.qms.module.notification.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8M — per-user email-digest cadence.
 *   IMMEDIATE (default) : send on event, today's behaviour.
 *   DAILY               : queue, flush once a day.
 *   WEEKLY              : queue, flush once a week (Monday).
 * Absence of a row = IMMEDIATE.
 */
@Entity
@Table(name = "qms_user_digest_pref")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserDigestPref {

    public enum Frequency { IMMEDIATE, DAILY, WEEKLY }

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false, length = 20)
    @Builder.Default
    private Frequency frequency = Frequency.IMMEDIATE;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PreUpdate @PrePersist
    void onSave() { updatedAt = LocalDateTime.now(); }
}
