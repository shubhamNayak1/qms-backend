package com.qms.module.qms.capa.ec.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
@Schema(description = "Request body for saving one EC questionnaire answer")
public class CapaEcAnswerRequest {

    @Schema(example = "EC01", description = "Question code (from qms_capa_ec_question)")
    private String questionCode;

    @Schema(example = "YES", description = "YES / NO / N_A")
    private String answer;

    @Schema(description = "Free-text remark")
    private String remark;
}
