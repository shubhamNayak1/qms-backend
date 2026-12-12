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
}
