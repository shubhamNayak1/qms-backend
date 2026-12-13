package com.qms.module.qms.transfer.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 4 Block #3 — history of a Transfer-Records operation.
 *
 * Writing a row is the audit trail for a bulk assignee rewrite across
 * CAPA / Deviation / Change Control / Incident / Market Complaint. The
 * actual record-level updates happen in the same transaction through
 * {@code RecordTransferService}.
 */
@Entity
@Table(name = "qms_record_transfer")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecordTransfer extends BaseEntity {

    @Column(name = "from_user_id", nullable = false) private Long fromUserId;
    @Column(name = "to_user_id",   nullable = false) private Long toUserId;

    @Column(name = "scope", nullable = false, length = 40)
    @Builder.Default
    private String scope = "ALL";

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "moved_capa")             @Builder.Default private Integer movedCapa = 0;
    @Column(name = "moved_deviation")        @Builder.Default private Integer movedDeviation = 0;
    @Column(name = "moved_change_control")   @Builder.Default private Integer movedChangeControl = 0;
    @Column(name = "moved_incident")         @Builder.Default private Integer movedIncident = 0;
    @Column(name = "moved_market_complaint") @Builder.Default private Integer movedMarketComplaint = 0;

    @Column(name = "executed_at") private LocalDateTime executedAt;
    @Column(name = "executed_by", length = 100) private String executedBy;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
