package com.qms.module.qms.changecontrol.dto.response;

import com.qms.module.qms.common.dto.response.QmsBaseResponse;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class ChangeControlResponse extends QmsBaseResponse {
    private String    changeType;
    private String    changeCategory;
    private Integer   temporaryPeriodDays;
    private Integer   temporaryBatchesAffected;
    private String    changeReason;
    private String    productMaterial;
    private String    productMaterialCode;
    private String    marketDetails;
    // P1 · Batch-5 — applicable markets multi-select CSV.
    private String    applicableMarkets;
    private String    preRemark;
    private String    initialAttachmentRef;
    // DMS resolution for initialAttachmentRef when it parses as a doc id.
    private Long      initialAttachmentDmsId;
    private String    initialAttachmentDmsNumber;
    private String    initialAttachmentDmsTitle;
    private String    initialAttachmentDmsVersion;
    private String    linkedCapaNumber;
    private String    riskLevel;
    // initialAssessment + riskAssessment are inherited from QmsBaseResponse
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
    private Boolean siteHeadRequired;
    private Boolean customerCommentRequired;
    private String  customerComment;

    // Round-N (2026-07-04) tester CC-Point-2 · Issues 1 + 2.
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
    private String qualitySystemName;
    private String ccSubtypeCode;
    private String ccSubtypeName;

    // Phase 4 Stage 7B — CC# issued at QA review.
    private String                      issuedCcNumber;
    private java.time.LocalDateTime     issuedAt;

    // Phase 4 Stage 7E — CFT selection.
    private String                      cftMode;
    private String                      cftGroupCode;
    private String                      cftGroupName;
    private String                      cftIndividualDeptIds;

    // Phase 4 Stage 7E — Customer / regulatory notification.
    private Boolean                     customerNotificationRequired;
    private String                      customerNotificationEmail;
    private Boolean                     customerNotificationSent;
    private java.time.LocalDateTime     customerNotificationSentAt;
    private Boolean                     regulatoryNotificationRequired;
    private String                      regulatoryNotificationAuthority;
    private Boolean                     regulatoryNotificationSent;
    private java.time.LocalDateTime     regulatoryNotificationSentAt;

    // Stage 15A (Batch-8) — QRM linkage.
    private Boolean                     qrmRequired;
    private String                      qrmReference;
    private String                      qrmOutcome;
    private java.time.LocalDateTime     qrmCompletedAt;
}
