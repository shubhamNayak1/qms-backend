package com.qms.module.qmsaudit.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One thing an audit found: somebody owns it and it has a due date. */
@Entity
@Table(name = "qms_audit_finding")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditFinding extends BaseEntity {

    public enum Severity { CRITICAL, MAJOR, MINOR, OBSERVATION }

    /** VOID: withdrawn with a reason; it stays readable but no longer counts. */
    public enum Status { OPEN, CLOSED, VOID }

    @Column(name = "audit_id", nullable = false)
    private Long auditId;

    /** 1, 2, 3 … within the audit. */
    @Column(name = "finding_no", nullable = false)
    private Integer findingNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private Severity severity;

    @Column(name = "text", nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "owner_name", nullable = false, length = 200)
    private String ownerName;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.OPEN;

    /** What was done, or why it was withdrawn. */
    @Column(name = "outcome", columnDefinition = "TEXT")
    private String outcome;

    @Column(name = "decided_by_name", length = 150)
    private String decidedByName;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "capa_id")
    private Long capaId;

    @Column(name = "capa_number", length = 30)
    private String capaNumber;
}
