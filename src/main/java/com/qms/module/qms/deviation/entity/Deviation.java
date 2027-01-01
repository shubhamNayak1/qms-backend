package com.qms.module.qms.deviation.entity;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.entity.QmsRecord;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_deviation", indexes = {
        @Index(name = "idx_dev_status",   columnList = "status"),
        @Index(name = "idx_dev_priority", columnList = "priority"),
        @Index(name = "idx_dev_number",   columnList = "record_number", unique = true),
        @Index(name = "idx_dev_assigned", columnList = "assigned_to_id")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Deviation extends QmsRecord implements com.qms.module.qms.duty.CapaFlag {

    /**
     * Parent Incident this Deviation was raised against. Per Kedar-sir spec
     * every Deviation must originate from an Incident where the HOD ticked
     * deviation_required and QA confirmed it during evaluation. The Initiator
     * picks the parent Incident on the Deviation create form; the form
     * pre-fills product/batch/process-area from the Incident.
     */
    @Column(name = "parent_incident_id")
    private Long parentIncidentId;

    /** Planned (pre-approved) or Unplanned (unexpected occurrence). */
    @Column(name = "deviation_type", length = 80)
    private String deviationType;   // Planned / Unplanned

    /** Shift on which the deviation was observed — General / First / Second / Night. */
    @Column(name = "shift", length = 20)
    private String shift;

    /** How the deviation was first reported — Verbal / Email / Telephonic. */
    @Column(name = "mode_of_intimation", length = 30)
    private String modeOfIntimation;

    /**
     * When the observation actually happened. Service-layer validation enforces
     * that this cannot be more than 24 hours older than record creation time —
     * late reports of older deviations must be filed as a separate root-cause
     * investigation, not back-dated here.
     */
    @Column(name = "observation_date")
    private LocalDateTime observationDate;

    /** Affected product batch or lot number. */
    @Column(name = "product_batch", length = 100)
    private String productBatch;

    /** Manufacturing or process area where the deviation occurred. */
    @Column(name = "process_area", length = 100)
    private String processArea;

    /** Assessment of quality/safety impact. */
    @Column(name = "impact_assessment", columnDefinition = "TEXT")
    private String impactAssessment;

    /** Whether a CAPA was raised as a result of this deviation. */
    @Column(name = "capa_required")
    @Builder.Default
    private Boolean capaRequired = false;

    @Column(name = "capa_not_needed_reason", columnDefinition = "TEXT")
    private String capaNotNeededReason;

    @Column(name = "capa_not_needed_by", length = 150)
    private String capaNotNeededBy;

    /** Reference to the linked CAPA record number. */
    @Column(name = "capa_reference", length = 30)
    private String capaReference;

    /**
     * CAPA record number generated at HOD Assessment when capaRequired is
     * flipped on. The HOD either creates a fresh CAPA (which stamps its
     * number back here) or links to an existing CAPA #.
     *
     * Kept distinct from {@link #capaReference} so the audit diff makes
     * the lifecycle moment explicit (HOD assessment vs. earlier note).
     */
    @Column(name = "linked_capa_number", length = 30)
    private String linkedCapaNumber;

    /** Regulatory reporting required? */
    @Column(name = "regulatory_reportable")
    @Builder.Default
    private Boolean regulatoryReportable = false;

    /**
     * Set at the 2nd PENDING_QA_REVIEW pass. When true the workflow routes
     * through PENDING_SITE_HEAD before reaching Head QA.
     */
    @Column(name = "site_head_required")
    @Builder.Default
    private Boolean siteHeadRequired = false;

    /**
     * Set at the 2nd PENDING_QA_REVIEW pass. When true the workflow routes
     * through PENDING_CUSTOMER_COMMENT in parallel with RA evaluation.
     */
    @Column(name = "customer_comment_required")
    @Builder.Default
    private Boolean customerCommentRequired = false;

    /** RA evaluation answer. Null = not recorded. */
    @Column(name = "regulatory_submission_required")
    private Boolean regulatorySubmissionRequired;

    @Column(name = "regulatory_submission_reference", columnDefinition = "TEXT")
    private String regulatorySubmissionReference;

    /**
     * Closure cover-sheet narrative captured at PENDING_VERIFICATION by
     * the originating dept HOD — the final summary printed for closure.
     */
    @Column(name = "investigation_summary", columnDefinition = "TEXT")
    private String investigationSummary;

    /**
     * P1 · Batch-3 — list of every batch screened for the same excursion.
     * Newline- or comma-separated; reader-friendly. {@code productBatch}
     * stays authoritative for grids.
     */
    @Column(name = "impacted_batches", columnDefinition = "TEXT")
    private String impactedBatches;

    /**
     * Stage 15A (Batch-7) — technique the investigator used (5-Why,
     * Fishbone, FTA, …). FK-style code into {@code qms_investigation_technique}.
     */
    @Column(name = "investigation_technique_code", length = 40)
    private String investigationTechniqueCode;

    /**
     * Stage 15A (Batch-7) — INV-#### stamped the first time the
     * investigation narrative is persisted. Service layer owns the
     * stamping; once set, the column never changes. Unique across
     * all Deviations (partial unique index in V110).
     */
    @Column(name = "investigation_number", length = 40)
    private String investigationNumber;

    // ── Phase 4 Stage 7B — Deviation Impact taxonomy ───────────────
    // Reuses the Phase 4 Stage 7A CC Quality System × Subtype tables
    // so the regulator sees one authoritative taxonomy across CC and
    // Deviation. No FK on the fact row — deactivating a code must
    // not fail an old Deviation.

    @Column(name = "quality_system_code", length = 40)
    private String qualitySystemCode;

    @Column(name = "impact_subtype_code", length = 60)
    private String impactSubtypeCode;

    // P1 · Batch-7 — explicit reference fields alongside product_batch.
    @Column(name = "batch_number", length = 100)
    private String batchNumber;
    @Column(name = "ar_number", length = 100)
    private String arNumber;
    @Column(name = "equipment_no", length = 100)
    private String equipmentNo;
    @Column(name = "document_no", length = 100)
    private String documentNo;

    /** Area Incharge's call on whether a full investigation is needed. */
    @Column(name = "investigation_required")
    private Boolean investigationRequired;

    /** P1 · Batch-11 — Investigation phase: PHASE_I / PHASE_II / PHASE_III. */
    @Column(name = "investigation_phase", length = 10)
    private String investigationPhase;

    // ── Phase 4 Stage 7D — repeat-record linking ───────────────────
    // When this Deviation recurs (same product_batch + process_area +
    // failure mode) the Initiator / HOD ties it back to the earlier
    // one so escalation rules fire automatically. Nullable: the first
    // occurrence has no parent.
    @Column(name = "repeat_of_deviation_id")
    private Long repeatOfDeviationId;

    @Column(name = "repeat_of_deviation_number", length = 30)
    private String repeatOfDeviationNumber;

    @Column(name = "is_repeat")
    @Builder.Default
    private Boolean isRepeat = false;

    // ── Phase 4 Stage 7D — Critical deviation QRM gate ─────────────
    // When category = Critical, DeviationService.close() requires
    // qrm_reference + qrm_outcome before CLOSED can be reached. These
    // columns hold the QRM document reference, the outcome narrative,
    // and when it was completed — printed on the closure PDF.
    @Column(name = "qrm_required")
    @Builder.Default
    private Boolean qrmRequired = false;

    @Column(name = "qrm_reference", length = 100)
    private String qrmReference;

    @Column(name = "qrm_outcome", columnDefinition = "TEXT")
    private String qrmOutcome;

    @Column(name = "qrm_completed_at")
    private LocalDateTime qrmCompletedAt;

    // ── Phase 4 Stage 7G — Investigation 4-phase tracker ───────────
    // Every Deviation walks through 4 phases per the reference deck:
    //   PROBLEM → CONTAIN → ANALYSE → ACT
    // Each phase carries a narrative + completion stamp. inv_current_phase
    // tracks the active phase so the UI knows which card to open.
    @Column(name = "inv_current_phase", length = 20)
    private String invCurrentPhase;

    @Column(name = "inv_problem_narrative", columnDefinition = "TEXT")
    private String invProblemNarrative;
    @Column(name = "inv_problem_completed_at")
    private LocalDateTime invProblemCompletedAt;
    @Column(name = "inv_problem_completed_by_name", length = 150)
    private String invProblemCompletedByName;

    @Column(name = "inv_contain_narrative", columnDefinition = "TEXT")
    private String invContainNarrative;
    @Column(name = "inv_contain_completed_at")
    private LocalDateTime invContainCompletedAt;
    @Column(name = "inv_contain_completed_by_name", length = 150)
    private String invContainCompletedByName;

    @Column(name = "inv_analyse_narrative", columnDefinition = "TEXT")
    private String invAnalyseNarrative;
    @Column(name = "inv_analyse_completed_at")
    private LocalDateTime invAnalyseCompletedAt;
    @Column(name = "inv_analyse_completed_by_name", length = 150)
    private String invAnalyseCompletedByName;

    @Column(name = "inv_act_narrative", columnDefinition = "TEXT")
    private String invActNarrative;
    @Column(name = "inv_act_completed_at")
    private LocalDateTime invActCompletedAt;
    @Column(name = "inv_act_completed_by_name", length = 150)
    private String invActCompletedByName;

    @PrePersist
    private void prePersist() { setRecordType(QmsRecordType.DEVIATION); }

    @Override public String capaNumber() { return linkedCapaNumber; }
    @Override public void capaNumber(String number) { linkedCapaNumber = number; capaReference = number; }
}
