package com.qms.module.qms.capa.ec.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter @Setter
public class CapaEcAnswerResponse {
    private Long          id;
    private Long          assessmentId;
    private String        questionCode;
    private Integer       questionSortOrder;
    private String        questionText;
    private String        answer;
    private String        remark;
    private Long          answeredById;
    private String        answeredByName;
    private LocalDateTime answeredAt;
}
