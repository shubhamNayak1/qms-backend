package com.qms.module.lms.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class TrainingHistoryImportResponse {

    private Long   userId;
    private String userName;
    private String batchLabel;
    private int    totalRecords;
    private int    imported;
    private int    skipped;
    private List<String> errors;
    private List<Long>   createdEnrollmentIds;
}
