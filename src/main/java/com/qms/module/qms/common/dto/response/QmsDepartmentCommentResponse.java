package com.qms.module.qms.common.dto.response;

import com.qms.common.enums.QmsRecordType;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Builder
public class QmsDepartmentCommentResponse {
    private Long          id;
    private QmsRecordType recordType;
    private Long          recordId;
    private Long          departmentId;
    private String        departmentName;
    private String        status;        // PENDING / COMPLETED
    private String        comment;
    private Boolean       actionRequired;
    private LocalDate     targetDate;
    private Long          doneById;
    private String        doneByName;
    private LocalDateTime doneAt;
    private LocalDateTime createdAt;

    // Void (rows are never deleted): set on rows withdrawn with a reason.
    private boolean       voided;
    private String        voidReason;
    private String        voidedBy;
    private java.time.LocalDateTime voidedAt;
}
