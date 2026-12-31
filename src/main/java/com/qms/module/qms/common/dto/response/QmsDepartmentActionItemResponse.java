package com.qms.module.qms.common.dto.response;

import lombok.Builder;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Builder
public class QmsDepartmentActionItemResponse {
    private Long          id;
    /** P1 · Batch-2 — human-readable AI-###### number derived from id. */
    private String        recordNumber;
    private Long          deptCommentId;
    private String        description;
    private LocalDate     targetDate;
    private String        status;
    private Boolean mandatory;
    private String actionTaken;
    private LocalDateTime completedAt;
    private Long          completedById;
    private String        completedByName;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    // Batch C RED-5 — dept-declared extension used when the action item
    // is overdue and the dept still needs to upload evidence.
    private LocalDate     extensionDate;
    private String        extensionReason;

    // Void (rows are never deleted): set on rows withdrawn with a reason.
    private boolean       voided;
    private String        voidReason;
    private String        voidedBy;
    private java.time.LocalDateTime voidedAt;
}
