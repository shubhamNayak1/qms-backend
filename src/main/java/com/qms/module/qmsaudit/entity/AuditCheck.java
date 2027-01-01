package com.qms.module.qmsaudit.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One question of an audit's checklist. A question is taken off with a reason, never deleted. */
@Entity
@Table(name = "qms_audit_check")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AuditCheck {

    public enum Answer { YES, NO, NOT_APPLICABLE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "audit_id", nullable = false, updatable = false)
    private Long auditId;

    @Column(name = "question", nullable = false, length = 1000)
    private String question;

    /** The clause or procedure it comes from. */
    @Column(name = "reference", length = 200)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer", length = 20)
    private Answer answer;

    @Column(name = "remark", columnDefinition = "TEXT")
    private String remark;

    @Column(name = "answered_by_name", length = 150)
    private String answeredByName;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    @Column(name = "removed_reason", length = 500)
    private String removedReason;

    @Column(name = "removed_by_name", length = 150)
    private String removedByName;

    @Column(name = "removed_at")
    private LocalDateTime removedAt;
}
