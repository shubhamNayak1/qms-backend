package com.qms.module.qms.transfer.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 7J — per-record audit trail for a Transfer-Records op.
 *
 * One row per affected record (across qms_capa / qms_deviation /
 * qms_change_control / qms_incident / qms_market_complaint). Written
 * in the same transaction as the parent {@link RecordTransfer} and the
 * native-SQL UPDATE that moves the assignee column.
 */
@Entity
@Table(name = "qms_record_transfer_line",
       indexes = {
           @Index(name = "idx_rtl_transfer", columnList = "transfer_id"),
           @Index(name = "idx_rtl_record",   columnList = "record_type,record_id")
       })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecordTransferLine extends BaseEntity {

    @Column(name = "transfer_id", nullable = false)
    private Long transferId;

    @Column(name = "record_type", nullable = false, length = 30)
    private String recordType;

    @Column(name = "record_id", nullable = false)
    private Long recordId;

    @Column(name = "record_number", length = 30)
    private String recordNumber;

    @Column(name = "previous_assignee_id")
    private Long previousAssigneeId;

    @Column(name = "previous_assignee_name", length = 150)
    private String previousAssigneeName;

    @Column(name = "new_assignee_id", nullable = false)
    private Long newAssigneeId;

    @Column(name = "new_assignee_name", length = 150)
    private String newAssigneeName;

    @Column(name = "previous_status", length = 40)
    private String previousStatus;

    @Column(name = "moved_at", nullable = false)
    @Builder.Default
    private LocalDateTime movedAt = LocalDateTime.now();

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
