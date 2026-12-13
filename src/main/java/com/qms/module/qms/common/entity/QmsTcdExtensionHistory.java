package com.qms.module.qms.common.entity;

import com.qms.common.base.BaseEntity;
import com.qms.common.enums.QmsRecordType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One row per target-date extension request on a QMS record — the audit-grade
 * history. The latest-state view stays on qms_&lt;module&gt;.target_date_extension_*.
 */
@Entity
@Table(name = "qms_tcd_extension_history",
       indexes = {
         @Index(name = "idx_tcdh_record", columnList = "record_type,record_id")
       })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QmsTcdExtensionHistory extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "record_type", nullable = false, length = 30)
    private QmsRecordType recordType;

    @Column(name = "record_id", nullable = false)
    private Long recordId;

    @Column(name = "previous_target_date")
    private LocalDate previousTargetDate;

    @Column(name = "requested_date", nullable = false)
    private LocalDate requestedDate;

    /** REGULATORY / RESOURCE / SCOPE_CHANGE / INVESTIGATION_DEPTH / DEPENDENCY / OTHER */
    @Column(name = "reason_code", nullable = false, length = 30)
    private String reasonCode;

    @Column(name = "reason_text", nullable = false, columnDefinition = "TEXT")
    private String reasonText;

    /** PENDING / APPROVED / REJECTED */
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "PENDING";

    @Column(name = "requested_by_id", nullable = false)
    private Long requestedById;

    @Column(name = "requested_at", nullable = false)
    @Builder.Default
    private LocalDateTime requestedAt = LocalDateTime.now();

    @Column(name = "decided_by_id")
    private Long decidedById;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_remark", columnDefinition = "TEXT")
    private String decisionRemark;

    // ── Phase 4 Stage 7G — approval ladder ────────────────────────
    /** 1, 2 or 3 — which extension attempt on this record. */
    @Column(name = "approval_level")
    private Integer approvalLevel;

    /** HOD / QA_HEAD / SITE_HEAD — the tier whose decision counts. */
    @Column(name = "required_approver_tier", length = 30)
    private String requiredApproverTier;
}
