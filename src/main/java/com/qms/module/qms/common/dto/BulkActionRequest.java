package com.qms.module.qms.common.dto;

import lombok.Data;

import java.util.List;

/**
 * Block #27 — payload for a multi-record action. ids is the selected rows;
 * targetStatus is the common status every row should transition to (or
 * null for a non-workflow action like REASSIGN); reassignToUserId carries
 * the new owner for the reassign action. comment is required for every
 * bulk operation so the audit trail keeps the 21-CFR-Part-11 "why" line.
 */
@Data
public class BulkActionRequest {
    private String     action;            // CLOSE / CANCEL / REASSIGN
    private List<Long> ids;
    private String     targetStatus;      // optional, filled in for CLOSE/CANCEL
    private Long       reassignToUserId;  // required for REASSIGN
    private String     comment;
    private String     signaturePassword; // Part-11 e-sign forwarded per row
}
