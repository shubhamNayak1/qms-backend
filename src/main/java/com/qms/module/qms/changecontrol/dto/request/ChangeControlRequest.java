package com.qms.module.qms.changecontrol.dto.request;

import com.qms.module.qms.common.dto.request.QmsBaseRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
@Schema(description = "Request body for creating or updating a Change Control record")
public class ChangeControlRequest extends QmsBaseRequest {

    @Schema(example = "Process", description = "Process / Equipment / Document / System / Supplier / Facility")
    private String changeType;

    @Schema(example = "Permanent", description = "Permanent or Temporary — Temporary unlocks the two period/batches fields below")
    private String changeCategory;

    @Schema(example = "90", description = "Days the Temporary change is in effect (required when changeCategory = Temporary)")
    private Integer temporaryPeriodDays;

    @Schema(example = "3", description = "Number of batches the Temporary change applies to (required when changeCategory = Temporary)")
    private Integer temporaryBatchesAffected;

    private String changeReason;

    @Schema(description = "Product / Material Name (Initiator-supplied at Create)")
    private String productMaterial;

    @Schema(description = "Product / Material Code (Initiator-supplied at Create)")
    private String productMaterialCode;

    @Schema(description = "Markets / regions impacted by the change (Initiator-supplied at Create)")
    private String marketDetails;
    // P1 · Batch-5 — CSV of market codes when subtype = Product Components.
    private String applicableMarkets;

    @Schema(description = "QA Phase-1 narrative — visible to invited depts during dept-comment fan-out")
    private String preRemark;

    @Schema(description = "DMS document id (or free-text reference) captured at Create as the Initiator's attachment")
    private String initialAttachmentRef;

    @Schema(description = "Optional CAPA record number this change is linked to (filled at PENDING_HOD)")
    private String linkedCapaNumber;

    @Schema(example = "Medium", description = "Low / Medium / High — set at QA_REVIEW stage")
    private String riskLevel;

    // initialAssessment + riskAssessment are inherited from QmsBaseRequest
    // (Round-2 F1: HOD's narrative and QA's narrative are separate fields).
    private String    implementationPlan;
    private LocalDate implementationDate;
    private Boolean   validationRequired;
    private String    validationDetails;
    private LocalDate validationCompletionDate;
    private Boolean   regulatorySubmissionRequired;
    private String    regulatorySubmissionReference;
    /** Batch B S3 — free-text country / territory of the RA submission. */
    private String    regulatorySubmissionCountry;
    /** Batch B S4 — QA's summary verdict at Phase 2, distinct from Post-Remark. */
    private String    qaEvaluationRemark;
    private String    rollbackPlan;

    @Schema(description = "Whether Site Head approval is required — routes through PENDING_SITE_HEAD step")
    private Boolean siteHeadRequired;

    @Schema(description = "Whether customer comment is required — routes through PENDING_CUSTOMER_COMMENT step")
    private Boolean customerCommentRequired;

    @Schema(description = "Customer comment text — filled during PENDING_CUSTOMER_COMMENT stage")
    private String customerComment;

    // ── Round-N (2026-07-04) tester CC-Point-2 · Issues 1 + 2 ──────
    // HOD Assessment 7-checkbox Impact panel + Initial Risk Assessment
    // toggle. All fields nullable so partial saves keep working.
    private Boolean impactOnQualification;
    private Boolean impactOnDocumentation;
    private Boolean impactOnValidation;
    private Boolean impactOnMaterialSource;
    private Boolean impactRegulatoryAspects;
    private Boolean impactOnArtworkPack;
    private Boolean impactOther;
    private String  impactOtherComment;

    private Boolean initialRiskAssessmentRequired;
    private String  initialRiskAssessment;

    // Phase 4 Stage 7A — CC taxonomy (TRackQS Quality System × Subtype).
    private String qualitySystemCode;
    private String ccSubtypeCode;

    // Phase 4 Stage 7E — CFT selection.
    @Schema(description = "CFT mode: GROUP (use cftGroupCode roster) or INDIVIDUAL (use cftIndividualDeptIds CSV)")
    private String cftMode;
    @Schema(description = "CFT group code when cftMode = GROUP (see qms_cft_group)")
    private String cftGroupCode;
    @Schema(description = "CSV of department ids when cftMode = INDIVIDUAL")
    private String cftIndividualDeptIds;

    // Phase 4 Stage 7E — Customer / regulatory notification toggles.
    private Boolean customerNotificationRequired;
    private String  customerNotificationEmail;
    private Boolean customerNotificationSent;
    private java.time.LocalDateTime customerNotificationSentAt;
    private Boolean regulatoryNotificationRequired;
    private String  regulatoryNotificationAuthority;
    private Boolean regulatoryNotificationSent;
    private java.time.LocalDateTime regulatoryNotificationSentAt;

    // Stage 15A (Batch-8) — QRM linkage (mirrors Deviation).
    private Boolean qrmRequired;
    private String  qrmReference;
    private String  qrmOutcome;
    private java.time.LocalDateTime qrmCompletedAt;
}
