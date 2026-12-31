package com.qms.module.qms.deviation.dto.response;

import com.qms.module.qms.common.dto.response.QmsBaseResponse;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class DeviationResponse extends QmsBaseResponse {
    private Long          parentIncidentId;
    private String        parentIncidentNumber;
    private String        deviationType;
    private String        shift;
    private String        modeOfIntimation;
    private LocalDateTime observationDate;
    private String        productBatch;
    private String        processArea;
    private String        impactAssessment;
    private Boolean       capaRequired;
    private String        capaReference;
    private String        linkedCapaNumber;
    private Boolean       regulatoryReportable;
    private Boolean       siteHeadRequired;
    private Boolean       customerCommentRequired;
    private Boolean regulatorySubmissionRequired;
    private String  regulatorySubmissionReference;
    private String        investigationSummary;
    // Stage 15A (Batch-7) — surfaced for the detail drawer & reports.
    private String        investigationTechniqueCode;
    private String        investigationNumber;
    // P1 · Batch-3 — impacted-batches multi-line block.
    private String        impactedBatches;

    // P1 · Batch-7 — explicit reference fields + Area-Incharge flag.
    private String        batchNumber;
    private String        arNumber;
    private String        equipmentNo;
    private String        documentNo;
    private Boolean       investigationRequired;
    // P1 · Batch-11 — Investigation phase.
    private String        investigationPhase;

    // Phase 4 Stage 7B — Deviation Impact taxonomy (shared with CC).
    private String qualitySystemCode;
    private String qualitySystemName;
    private String impactSubtypeCode;
    private String impactSubtypeName;

    // Phase 4 Stage 7D — repeat-record linking.
    private Long          repeatOfDeviationId;
    private String        repeatOfDeviationNumber;
    private Boolean       isRepeat;

    // Phase 4 Stage 7D — Critical deviation QRM gate.
    private Boolean       qrmRequired;
    private String        qrmReference;
    private String        qrmOutcome;
    private LocalDateTime qrmCompletedAt;

    // Phase 4 Stage 7G — Investigation 4-phase tracker.
    private String        invCurrentPhase;
    private String        invProblemNarrative;
    private LocalDateTime invProblemCompletedAt;
    private String        invProblemCompletedByName;
    private String        invContainNarrative;
    private LocalDateTime invContainCompletedAt;
    private String        invContainCompletedByName;
    private String        invAnalyseNarrative;
    private LocalDateTime invAnalyseCompletedAt;
    private String        invAnalyseCompletedByName;
    private String        invActNarrative;
    private LocalDateTime invActCompletedAt;
    private String        invActCompletedByName;
}
