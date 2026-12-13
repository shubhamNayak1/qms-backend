package com.qms.module.qms.common.dto.request;

import com.qms.common.enums.QmsStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@Schema(description = "Request body for a workflow status transition")
public class WorkflowRequest {

    @NotNull(message = "Target status is required")
    @Schema(description = "The status to transition to", example = "PENDING_HOD")
    private QmsStatus targetStatus;

    @NotBlank(message = "Comment is required for every workflow action")
    @Size(max = 1000, message = "Comment must not exceed 1000 characters")
    @Schema(description = "Mandatory comment explaining the transition reason — captured in the audit history with timestamp")
    private String comment;

    /**
     * 21 CFR Part 11 §11.200(a)(1)(ii) second-factor password challenge.
     * Required when the target status demands an e-signature
     * (APPROVED / CLOSED / REJECTED and similar terminal/decision states).
     */
    @Schema(description = "Current user's password — required for e-signed terminal transitions.")
    private String signaturePassword;

    @Schema(description = "Declared meaning of the signature: APPROVAL | REVIEW | AUTHORSHIP | RESPONSIBILITY | VERIFICATION | REJECTION.",
            example = "APPROVAL")
    private String signatureMeaning;
}
