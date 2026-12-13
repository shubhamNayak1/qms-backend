package com.qms.module.qms.deviation.dto.response;

import com.qms.module.qms.common.dto.response.QmsBaseResponse;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class DeviationResponse extends QmsBaseResponse {
    private Long          parentIncidentId;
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
    private String        investigationSummary;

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
