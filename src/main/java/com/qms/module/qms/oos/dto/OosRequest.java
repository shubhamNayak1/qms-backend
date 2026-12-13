package com.qms.module.qms.oos.dto;

import com.qms.common.enums.Priority;
import lombok.Data;

import java.time.LocalDate;

/** Create / update payload for an OOS record. */
@Data
public class OosRequest {
    private String   title;
    private String   description;
    private Priority priority;

    private String   productName;
    private String   batchNumber;
    private String   testName;
    private String   testMethod;
    private String   specification;
    private String   observedResult;
    private String   sampleReference;
    private Long     analystId;
    private String   analystName;
    private String   limsReference;

    private Long     departmentId;
    private String   departmentName;
    private LocalDate dueDate;
}
