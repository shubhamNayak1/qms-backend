package com.qms.module.qms.capa.dto.response;

import com.qms.module.qms.common.dto.response.QmsBaseResponse;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class CapaResponse extends QmsBaseResponse {

    private String    capaOrigin;
    private String    parentRecordType;
    private Long      parentRecordId;
    private String    parentRecordNumber;
    private String    source;
    private String    capaType;
    private String    referenceDocumentNo;
    private String    productName;
    private String    batchNumber;
    private String    preventiveAction;
    // Phase 4 Stage 7C — corrective/preventive split + interim controls + TCD gate.
    private String    correctiveAction;
    private String    interimControls;
    private String    tcdJustification;
    /** The target date is further away than allowed without a written reason. */
    private Boolean   tcdReasonNeeded;
    // Phase 4 Stage 7F — root-cause fields + re-categorisation audit trail.
    private String    rootCauseNarrative;
    private String    rootCauseCategory;
    // Stage 15A (Batch-6) — CSV of codes from the V109 catalogue.
    private String    rootCauseCategoryCodes;

    // Stage 15A (Batch-8) — QRM linkage.
    private Boolean   qrmRequired;
    private String    qrmReference;
    private String    qrmOutcome;
    private java.time.LocalDateTime qrmCompletedAt;
    private String    originalCategory;
    private java.time.LocalDateTime recategorizedAt;
    private String    recategorizationReason;
    private Boolean   siteHeadRequired;
    private String    verificationReviewComment;
    private LocalDate effectivenessCheckDate;
    private String    effectivenessResult;
    private Boolean   isEffective;
    private String    assessmentFrequency;
    private Integer   assessmentCount;
    private String    assessmentSummaryStatus;
    private String    linkedDeviationNumber;
}
