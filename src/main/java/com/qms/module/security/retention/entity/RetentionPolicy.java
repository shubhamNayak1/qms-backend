package com.qms.module.security.retention.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_retention_policy",
       uniqueConstraints = @UniqueConstraint(columnNames = "record_type"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RetentionPolicy extends BaseEntity {

    /** Nothing is ever deleted: the strongest action is ARCHIVE (record kept, flagged archived). */
    public enum Action { NOOP, ARCHIVE }

    @Column(name = "record_type", nullable = false, length = 40) private String recordType;

    @Column(name = "retention_days", nullable = false) private Integer retentionDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 10)
    @Builder.Default
    private Action action = Action.NOOP;

    @Column(name = "legal_hold", nullable = false)
    @Builder.Default
    private boolean legalHold = false;

    @Column(name = "notes", columnDefinition = "TEXT") private String notes;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
