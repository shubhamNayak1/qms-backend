package com.qms.module.dms.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class SubmitRequest {
    @Size(max = 1000, message = "Comments must not exceed 1000 characters")
    private String comments;
    /** Everyone named here must approve. Empty: any one person with the approve permission. */
    private List<Long> approverIds;
    /** The same for the review before the approval, for types that have one. */
    private List<Long> reviewerIds;
}
