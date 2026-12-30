package com.qms.module.audit.review;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Someone reviewed the audit trail of a period and signed for it. Never changed afterwards. */
@Entity
@Table(name = "audit_trail_reviews")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class TrailReview {

    public enum Result { NO_FINDINGS, FINDINGS }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "from_date", nullable = false, updatable = false) private LocalDate from;
    @Column(name = "to_date",   nullable = false, updatable = false) private LocalDate to;
    /** What was looked at; empty means everything. */
    @Enumerated(EnumType.STRING) @Column(updatable = false) private AuditModule module;
    @Enumerated(EnumType.STRING) @Column(updatable = false) private AuditAction action;
    @Column(updatable = false) private String username;
    @Column(nullable = false, updatable = false) private Long entries;
    @Column(name = "failed_entries", nullable = false, updatable = false) private Long failedEntries;
    /** Entries up to this one were there when it was signed. */
    @Column(name = "last_entry_id", updatable = false) private Long lastEntryId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private Result result;
    @Column(nullable = false, updatable = false) private String remark;
    @Column(name = "reviewed_by_id", nullable = false, updatable = false) private Long reviewedById;
    @Column(name = "reviewed_by_name", nullable = false, updatable = false) private String reviewedByName;
    @Column(name = "reviewed_at", nullable = false, updatable = false) private LocalDateTime reviewedAt;
}
