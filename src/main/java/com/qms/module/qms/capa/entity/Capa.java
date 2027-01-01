package com.qms.module.qms.capa.entity;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.entity.QmsRecord;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

/**
 * Corrective And Preventive Action record.
 *
 * Extends QmsRecord for all shared fields (status, priority, assignment,
 * dates, workflow history). Only CAPA-specific fields are defined here.
 */
@Entity
@Table(
    name = "qms_capa",
    indexes = {
        @Index(name = "idx_capa_status",   columnList = "status"),
        @Index(name = "idx_capa_priority", columnList = "priority"),
        @Index(name = "idx_capa_assigned", columnList = "assigned_to_id"),
        @Index(name = "idx_capa_number",   columnList = "record_number", unique = true),
        @Index(name = "idx_capa_due",      columnList = "due_date")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Capa extends QmsRecord {

    // ── Origin / polymorphic parent ───────────────────────────
    /** NEW or EXISTING — set at create time. */
    @Column(name = "capa_origin", length = 20)
    private String capaOrigin;

    /**
     * Polymorphic parent type: INCIDENT / DEVIATION / CHANGE_CONTROL /
     * MARKET_COMPLAINT. NULL when capaOrigin = NEW.
     */
    @Column(name = "parent_record_type", length = 30)
    private String parentRecordType;

    @Column(name = "parent_record_id")
    private Long parentRecordId;

    /** Denormalised parent record number for cross-link UI. */
    @Column(name = "parent_record_number", length = 30)
    private String parentRecordNumber;

    /** The CAPA that QA raised because this one was found not effective. */
    @Column(name = "follow_up_capa_id")
    private Long followUpCapaId;

    /** Origin of the CAPA — what triggered it. */
    @Column(name = "source", length = 100)
    private String source;  // Audit, Complaint, Deviation, Inspection, Internal

    /** CAPA type classification. */
    @Column(name = "capa_type", length = 80)
    private String capaType;  // Corrective / Preventive / Both

    /** SOP / protocol / spec document the CAPA traces back to. */
    @Column(name = "reference_document_no", length = 100)
    private String referenceDocumentNo;

    /** Product the CAPA protects. */
    @Column(name = "product_name", length = 255)
    private String productName;

    /** Specific batch impacted, if applicable. */
    @Column(name = "batch_number", length = 100)
    private String batchNumber;

    /** Description of preventive measures taken. */
    @Column(name = "preventive_action", columnDefinition = "TEXT")
    private String preventiveAction;

    /**
     * Phase 4 Stage 7C — CAPA corrective/preventive split.
     * Narrative of the corrective action (what fixes the symptom now).
     * Paired with {@link #preventiveAction}; a CAPA of type Both carries
     * both columns rather than overloading the preventive_action text.
     */
    @Column(name = "corrective_action", columnDefinition = "TEXT")
    private String correctiveAction;

    /**
     * Phase 4 Stage 7C — containment before CAPA is executed.
     * Immediate controls the Initiator / Assignee put in place to
     * mitigate risk while the CAPA is pending approval.
     */
    @Column(name = "interim_controls", columnDefinition = "TEXT")
    private String interimControls;

    /**
     * Phase 4 Stage 7C — free-text justification required when the
     * Target Completion Date is set > 30 days out from today.
     * The service applyCapaFields layer gates writes on this.
     */
    @Column(name = "tcd_justification", columnDefinition = "TEXT")
    private String tcdJustification;

    // ── Phase 4 Stage 7F — root-cause-driven re-categorisation ─────
    /**
     * Narrative of the identified root cause. Captured during
     * investigation; separate from the category judgment itself so
     * reports can show "what caused it" alongside "how severe".
     */
    @Column(name = "root_cause_narrative", columnDefinition = "TEXT")
    private String rootCauseNarrative;

    /**
     * Category suggested by the root-cause analysis. May match the
     * initial category or justify a re-categorisation.
     *
     * <p>Back-compat: this single-value column was added in V90 before
     * the multi-select catalogue existed. It now holds the FIRST code
     * from {@link #rootCauseCategoryCodes}, kept in sync at the service
     * layer so existing BI queries continue to work.
     */
    @Column(name = "root_cause_category", length = 20)
    private String rootCauseCategory;

    /**
     * Stage 15A (Batch-6) — comma-separated list of codes from the
     * {@code qms_root_cause_category} catalogue (V109). TRackQS lets a
     * CAPA pick one or more root causes; this column carries the full
     * picklist while {@link #rootCauseCategory} mirrors the first.
     */
    @Column(name = "root_cause_category_codes", columnDefinition = "TEXT")
    private String rootCauseCategoryCodes;

    /**
     * Captured the first time the category changes — the original
     * severity assigned at creation. NULL until the first re-cat.
     * Preserves the regulator-visible original judgment.
     */
    @Column(name = "original_category", length = 20)
    private String originalCategory;

    @Column(name = "recategorized_at")
    private java.time.LocalDateTime recategorizedAt;

    /**
     * Mandatory narrative on every re-categorisation. Audit log keys
     * off the @Audited UPDATE annotation; this field preserves the
     * actor-supplied reason inline for readers of the record.
     */
    @Column(name = "recategorization_reason", columnDefinition = "TEXT")
    private String recategorizationReason;

    /**
     * Set at the 2nd PENDING_QA_REVIEW pass — drives the optional
     * PENDING_SITE_HEAD branch.
     */
    @Column(name = "site_head_required")
    @Builder.Default
    private Boolean siteHeadRequired = false;

    /**
     * QA Reviewer narrative captured at PENDING_VERIFICATION_REVIEW —
     * accept or reject the dept HOD's verification.
     */
    @Column(name = "verification_review_comment", columnDefinition = "TEXT")
    private String verificationReviewComment;

    /** Date on which the effectiveness of the CAPA will be checked. */
    @Column(name = "effectiveness_check_date")
    private LocalDate effectivenessCheckDate;

    /** Result of the effectiveness verification. */
    @Column(name = "effectiveness_result", columnDefinition = "TEXT")
    private String effectivenessResult;

    /** Whether the CAPA was verified as effective. */
    @Column(name = "is_effective")
    private Boolean isEffective;

    // ── Effectiveness-assessment lifecycle ────────────────────
    /** MONTHLY / QUARTERLY / SEMI_ANNUAL / ANNUAL — set at CLOSED by Head QA. */
    @Column(name = "assessment_frequency", length = 20)
    private String assessmentFrequency;

    /** Number of scheduled effectiveness assessments. */
    @Column(name = "assessment_count")
    private Integer assessmentCount;

    /**
     * Denormalised summary of qms_capa_assessments status:
     * NOT_REQUIRED / IN_PROGRESS / COMPLETE.
     */
    @Column(name = "assessment_summary_status", length = 20)
    @Builder.Default
    private String assessmentSummaryStatus = "NOT_REQUIRED";

    /**
     * Reference to a linked Deviation record (if this CAPA arose from one).
     *
     * <p><b>Legacy</b> — kept as a read-only view for rows created before
     * V24. New code should rely on {@link #parentRecordType} +
     * {@link #parentRecordNumber} for cross-module linking.</p>
     */
    @Column(name = "linked_deviation_number", length = 30)
    private String linkedDeviationNumber;

        // ── Stage 15A (Batch-8) — QRM linkage (mirrors Deviation V88) ──────
    @Column(name = "qrm_required")
    private Boolean qrmRequired;

    @Column(name = "qrm_reference", length = 100)
    private String qrmReference;

    @Column(name = "qrm_outcome", columnDefinition = "TEXT")
    private String qrmOutcome;

    @Column(name = "qrm_completed_at")
    private java.time.LocalDateTime qrmCompletedAt;

    @PrePersist
    private void prePersist() {
        setRecordType(QmsRecordType.CAPA);
    }
}
