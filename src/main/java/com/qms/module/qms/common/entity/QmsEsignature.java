package com.qms.module.qms.common.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * One row per e-signed workflow action (Approve / Close / Reject / Verify).
 * Immutable in practice — nothing updates these; the soft-delete flag exists
 * only because it comes with BaseEntity. Treat as append-only.
 *
 * Paired with an AuditLog entry written through the usual @Audited path;
 * this row is the FDA Part 11 evidence of the password challenge itself.
 */
@Entity
@Table(name = "qms_esignatures",
       indexes = {
         @Index(name = "ix_qesig_record", columnList = "record_type,record_id"),
         @Index(name = "ix_qesig_user",   columnList = "user_id")
       })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class QmsEsignature extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "user_name", nullable = false, length = 160)
    private String userName;

    @Column(name = "user_full_name", length = 200)
    private String userFullName;

    @Column(name = "record_type", nullable = false, length = 60)
    private String recordType;

    @Column(name = "record_id", nullable = false)
    private Long recordId;

    @Column(name = "record_number", length = 64)
    private String recordNumber;

    @Column(name = "action", nullable = false, length = 40)
    private String action;

    @Column(name = "target_status", length = 60)
    private String targetStatus;

    /** APPROVAL / REVIEW / AUTHORSHIP / RESPONSIBILITY / VERIFICATION / REJECTION — enforced by DB CHECK. */
    @Column(name = "meaning", nullable = false, length = 40)
    private String meaning;

    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    @Column(name = "ip_address", length = 60)
    private String ipAddress;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Column(name = "signed_at", nullable = false)
    private LocalDateTime signedAt;
}
