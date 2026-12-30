package com.qms.module.dms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** Periodic review: still correct, needs a change, or no longer needed. */
@Data
public class ReviewRequest {
    private com.qms.module.dms.entity.DocumentReview.Outcome outcome = com.qms.module.dms.entity.DocumentReview.Outcome.NO_CHANGE;
    /** Needed when nothing changes; otherwise 90 days ahead unless given. */
    private LocalDate nextReviewDate;
    @NotBlank(message = "Write what was reviewed")
    @Size(max = 1000, message = "Comments must not exceed 1000 characters")
    private String comments;
}
