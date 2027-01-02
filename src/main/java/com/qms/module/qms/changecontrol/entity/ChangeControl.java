package com.qms.module.qms.changecontrol.entity;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.entity.QmsRecord;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(name = "qms_change_control", indexes = {
        @Index(name = "idx_cc_status",   columnList = "status"),
        @Index(name = "idx_cc_priority", columnList = "priority"),
        @Index(name = "idx_cc_number",   columnList = "record_number", unique = true),
        @Index(name = "idx_cc_type",     columnList = "change_type")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeControl extends QmsRecord {

    /** Process / Equipment / Document / System / Supplier / Facility */
    @Column(name = "change_type", length = 80)
    private String changeType;

    /**
     * Permanent / Temporary. Temporary category unlocks the two sub-fields
     * below (period in days, batches affected). A Temporary change is one
     * that lapses on its own at a set date / batch count — typical in
     * pharma for one-batch material swaps during a shortage.
     */
    @Column(name = "change_category", length = 30)
    private String changeCategory;

    /** Duration in days the Temporary change is in effect. Null for Permanent. */
    @Column(name = "temporary_period_days")
    private Integer temporaryPeriodDays;

    /** Number of batches the Temporary change applies to. Null for Permanent. */
    @Column(name = "temporary_batches_affected")
    private Integer temporaryBatchesAffected;

    @Column(name = "change_reason", columnDefinition = "TEXT")
    private String changeReason;

    /** Product / Material Name typed on the Create page. */
    @Column(name = "product_material", length = 255)
    private String productMaterial;

    /**
     * Product / Material Code typed on the Create page — split from
     * {@link #productMaterial} per the May-2026 tester feedback so the
     * material code becomes a discrete column reports can filter on.
     */
    @Column(name = "product_material_code", length = 100)
    private String productMaterialCode;

    /** Markets / regions impacted — typed on the Create page. */
    @Column(name = "market_details", columnDefinition = "TEXT")
    private String marketDetails;

    /**
     * P1 · Batch-5 — CSV of market codes (US, EU, JP, CN, BR, MX, ...).
     * Rendered only when the CC subtype resolves to the "Product
     * Components" family. {@code marketDetails} stays as free-text
     * context (ex. "pilot batch — only Boston DC", "rolling cutover").
     */
    @Column(name = "applicable_markets", columnDefinition = "TEXT")
    private String applicableMarkets;

    /**
     * QA's pre-dept-comment narrative captured at QA Evaluation Phase 1.
     * Visible to every invited dept HOD while they fill their per-dept
     * comments — gives them a single QA context paragraph instead of
     * forcing them to hunt through prior status history.
     */
    @Column(name = "pre_remark", columnDefinition = "TEXT")
    private String preRemark;

    /**
     * DMS document id (or free text) captured at Create time as the
     * Initiator's supporting attachment. Resolves to the DMS title /
     * version on the response — same parse-as-numeric-id pattern as
     * the dept-attachments table.
     */
    @Column(name = "initial_attachment_ref", length = 255)
    private String initialAttachmentRef;

    /**
     * Optional CAPA record number this change is linked to. Filled by the
     * HOD at PENDING_HOD review; the UI deep-links to the CAPA detail page
     * when the value matches a known record.
     */
    @Column(name = "linked_capa_number", length = 30)
    private String linkedCapaNumber;

    /** Low / Medium / High — set by QA Reviewer at QA_REVIEW stage. */
    @Column(name = "risk_level", length = 20)
    private String riskLevel;

    // risk_assessment moved to QmsRecord parent (shared across all modules)

    @Column(name = "implementation_plan", columnDefinition = "TEXT")
    private String implementationPlan;

    @Column(name = "implementation_date")
    private LocalDate implementationDate;

    @Column(name = "validation_required")
    @Builder.Default
    private Boolean validationRequired = false;

    @Column(name = "validation_details", columnDefinition = "TEXT")
    private String validationDetails;

    @Column(name = "validation_completion_date")
    private LocalDate validationCompletionDate;

    /** Regulatory submission required for this change? */
    @Column(name = "regulatory_submission_required")
    @Builder.Default
    private Boolean regulatorySubmissionRequired = false;

    @Column(name = "regulatory_submission_reference", length = 100)
    private String regulatorySubmissionReference;

    /**
     * Batch B S3 (2026-07-19): free-text country / territory of the
     * regulatory submission. Captured by RA at PENDING_RA_REVIEW alongside
     * the Dossier reference. Optional — some submissions are multi-region
     * and RA leaves this blank.
     */
    @Column(name = "regulatory_submission_country", columnDefinition = "TEXT")
    private String regulatorySubmissionCountry;

    /**
     * Batch B S4 (2026-07-19): QA's summary verdict at Phase 2, captured
     * alongside the Post-Remark. The tester's reference doc lists this as
     * a distinct field ("QA Evaluation Remark") and the old code was
     * conflating it with Post-Remark.
     */
    @Column(name = "qa_evaluation_remark", columnDefinition = "TEXT")
    private String qaEvaluationRemark;

    @Column(name = "rollback_plan", columnDefinition = "TEXT")
    private String rollbackPlan;

    /**
     * Whether this change requires Site Head approval (routes through PENDING_SITE_HEAD).
     */
    @Column(name = "site_head_required")
    @Builder.Default
    private Boolean siteHeadRequired = false;

    // customer_comment moved to QmsRecord parent (shared with all modules).
    // customer_comment_required is kept here under its existing DB column name
    // for backwards compatibility with the existing request/response DTOs —
    // it routes the workflow through PENDING_CUSTOMER_COMMENT specifically for
    // Change Control. The parent's customer_communication_required is the
    // generic equivalent for other modules.
    @Column(name = "customer_comment_required")
    @Builder.Default
    private Boolean customerCommentRequired = false;

    // ── Round-N (2026-07-04) tester CC-Point-2 · Issue 1 ───────────
    // The HOD Assessment form gains a 7-checkbox "Impact" panel so
    // the HOD can flag what areas of the business are affected.
    // Each column defaults to FALSE via the V29 migration; the entity
    // marks them non-nullable via @Builder.Default to match.

    @Column(name = "impact_on_qualification")
    @Builder.Default
    private Boolean impactOnQualification = false;

    @Column(name = "impact_on_documentation")
    @Builder.Default
    private Boolean impactOnDocumentation = false;

    @Column(name = "impact_on_validation")
    @Builder.Default
    private Boolean impactOnValidation = false;

    @Column(name = "impact_on_material_source")
    @Builder.Default
    private Boolean impactOnMaterialSource = false;

    @Column(name = "impact_regulatory_aspects")
    @Builder.Default
    private Boolean impactRegulatoryAspects = false;

    @Column(name = "impact_on_artwork_pack")
    @Builder.Default
    private Boolean impactOnArtworkPack = false;

    @Column(name = "impact_other")
    @Builder.Default
    private Boolean impactOther = false;

    /** Populated only when {@link #impactOther} is TRUE. */
    @Column(name = "impact_other_comment", columnDefinition = "TEXT")
    private String impactOtherComment;

    // ── Round-N tester CC-Point-2 · Issue 2 ────────────────────────
    // Initial Risk Assessment toggle + conditional narrative. Same
    // pattern as regulatory_submission_required + reference: boolean
    // gates whether the narrative field is required.

    @Column(name = "initial_risk_assessment_required")
    @Builder.Default
    private Boolean initialRiskAssessmentRequired = false;

    @Column(name = "initial_risk_assessment", columnDefinition = "TEXT")
    private String initialRiskAssessment;

    // ── Phase 4 Stage 7A — CC Quality System × Subtype taxonomy ────
    // Codes only; no FK on the row so an old CC survives a code's
    // later deactivation. Read side joins to qms_cc_quality_system /
    // qms_cc_subtype to render display names.

    @Column(name = "quality_system_code", length = 40)
    private String qualitySystemCode;

    @Column(name = "cc_subtype_code", length = 60)
    private String ccSubtypeCode;

    // ── Phase 4 Stage 7B — CC# formally issued at QA review ────────
    // record_number is the stable internal id assigned at creation;
    // issued_cc_number is the regulator-visible CC# set once, when
    // the record first enters PENDING_QA_REVIEW. issued_at carries
    // the issuance timestamp.

    @Column(name = "issued_cc_number", length = 30, unique = true)
    private String issuedCcNumber;

    @Column(name = "issued_at")
    private java.time.LocalDateTime issuedAt;

    // ── Phase 4 Stage 7E — CFT selection ───────────────────────────
    // GROUP = predefined roster (cft_group_code points at qms_cft_group);
    // INDIVIDUAL = manual pick, ids land in cft_individual_dept_ids (CSV).
    // The engine's existing dept-comment fan-out still keys off the
    // QmsDepartmentComment rows the UI writes per selected dept; these
    // columns just persist the selection so a reviewer re-opening the
    // record sees what was picked.
    @Column(name = "cft_mode", length = 20)
    private String cftMode;

    @Column(name = "cft_group_code", length = 40)
    private String cftGroupCode;

    @Column(name = "cft_individual_dept_ids", length = 1000)
    private String cftIndividualDeptIds;

    // ── Phase 4 Stage 7E — Customer notification ───────────────────
    // Distinct from customer_comment_required (which routes the workflow
    // through PENDING_CUSTOMER_COMMENT). This is the POST-approval
    // obligation to notify downstream customers that the change is live.
    @Column(name = "customer_notification_required")
    @Builder.Default
    private Boolean customerNotificationRequired = false;

    @Column(name = "customer_notification_email", length = 255)
    private String customerNotificationEmail;

    @Column(name = "customer_notification_sent")
    @Builder.Default
    private Boolean customerNotificationSent = false;

    @Column(name = "customer_notification_sent_at")
    private java.time.LocalDateTime customerNotificationSentAt;

    @Column(name = "customer_notification_note", columnDefinition = "TEXT")
    private String customerNotificationNote;

    @Column(name = "customer_notification_by", length = 150)
    private String customerNotificationBy;

    // ── Phase 4 Stage 7E — Regulatory notification ─────────────────
    // Distinct from regulatory_submission_* (pre-approval dossier).
    // This is the POST-approval notification to the regulator that the
    // change has taken effect.
    @Column(name = "regulatory_notification_required")
    @Builder.Default
    private Boolean regulatoryNotificationRequired = false;

    @Column(name = "regulatory_notification_authority", length = 255)
    private String regulatoryNotificationAuthority;

    @Column(name = "regulatory_notification_sent")
    @Builder.Default
    private Boolean regulatoryNotificationSent = false;

    @Column(name = "regulatory_notification_sent_at")
    private java.time.LocalDateTime regulatoryNotificationSentAt;

    @Column(name = "regulatory_notification_note", columnDefinition = "TEXT")
    private String regulatoryNotificationNote;

    @Column(name = "regulatory_notification_by", length = 150)
    private String regulatoryNotificationBy;

    // ── The end of a temporary change ─────────────────────────────

    @Column(name = "temporary_ended_on")
    private LocalDate temporaryEndedOn;

    /** BACK (to the earlier state) or PERMANENT. */
    @Column(name = "temporary_end_outcome", length = 20)
    private String temporaryEndOutcome;

    @Column(name = "temporary_end_note", columnDefinition = "TEXT")
    private String temporaryEndNote;

    @Column(name = "temporary_ended_by", length = 150)
    private String temporaryEndedBy;

    // ── Effectiveness check after closing (RecordDuties) ──────────

    /** Decided before closing; null while nobody has decided. */
    @Column(name = "effectiveness_needed")
    private Boolean effectivenessNeeded;

    /** What will be checked, or why no check is needed. */
    @Column(name = "effectiveness_plan_note", columnDefinition = "TEXT")
    private String effectivenessPlanNote;

    @Column(name = "effectiveness_plan_by", length = 150)
    private String effectivenessPlanBy;

    @Column(name = "effectiveness_due")
    private LocalDate effectivenessDue;

    /** EFFECTIVE or NOT_EFFECTIVE. */
    @Column(name = "effectiveness_result", length = 20)
    private String effectivenessResult;

    @Column(name = "effectiveness_note", columnDefinition = "TEXT")
    private String effectivenessNote;

    @Column(name = "effectiveness_checked_on")
    private LocalDate effectivenessCheckedOn;

    @Column(name = "effectiveness_checked_by", length = 150)
    private String effectivenessCheckedBy;

    /** The CAPA raised because the change was not effective. */
    @Column(name = "effectiveness_capa_number", length = 50)
    private String effectivenessCapaNumber;

    // ── Stage 15A (Batch-8) — QRM linkage (mirrors Deviation V88) ──────
    // Free-text reference into the QRM document register. qrmOutcome and
    // qrmCompletedAt are stamped by the QA Reviewer once the referenced
    // QRM is signed off externally.
    @Column(name = "qrm_required")
    @Builder.Default
    private Boolean qrmRequired = false;

    @Column(name = "qrm_reference", length = 100)
    private String qrmReference;

    @Column(name = "qrm_outcome", columnDefinition = "TEXT")
    private String qrmOutcome;

    @Column(name = "qrm_completed_at")
    private java.time.LocalDateTime qrmCompletedAt;

    @PrePersist
    private void prePersist() { setRecordType(QmsRecordType.CHANGE_CONTROL); }

    /** The day the change took effect; until that is recorded, the planned day. */
    public LocalDate temporaryStart() { return getVerificationEffectiveOn() != null ? getVerificationEffectiveOn() : implementationDate; }

    /** When a temporary change is over, or null while its start or length is not known. */
    public LocalDate temporaryEnd() {
        return temporaryStart() == null || temporaryPeriodDays == null ? null : temporaryStart().plusDays(temporaryPeriodDays);
    }
}
