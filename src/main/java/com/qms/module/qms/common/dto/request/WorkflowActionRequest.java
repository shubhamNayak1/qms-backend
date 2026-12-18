package com.qms.module.qms.common.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * JSON body for the named workflow actions (submit / approve / reject /
 * close / cancel / reopen).
 *
 * The remark used to travel as a {@code ?comment=} query parameter, which
 * put free text (rich-text HTML) into URLs — logged by proxies and capped
 * at ~8 KB. It now travels in the body. The query parameter is still read
 * as a fallback so older clients keep working.
 */
@Data
@Schema(description = "Remark and e-signature for a workflow action")
public class WorkflowActionRequest {

    @Schema(description = "Remark / justification recorded on the audit trail")
    private String comment;

    @Schema(description = "Current user's password — every workflow action is e-signed (21 CFR Part 11)")
    private String signaturePassword;

    @Schema(description = "APPROVAL | REVIEW | AUTHORSHIP | RESPONSIBILITY | VERIFICATION | REJECTION")
    private String signatureMeaning;

    /** Body comment wins; falls back to the legacy query parameter. */
    public static String commentOf(WorkflowActionRequest body, String queryComment) {
        if (body != null && body.getComment() != null && !body.getComment().isBlank()) {
            return body.getComment();
        }
        return queryComment;
    }

    public static String passwordOf(WorkflowActionRequest body, String queryPassword) {
        if (body != null && body.getSignaturePassword() != null && !body.getSignaturePassword().isBlank()) {
            return body.getSignaturePassword();
        }
        return queryPassword;
    }
}
