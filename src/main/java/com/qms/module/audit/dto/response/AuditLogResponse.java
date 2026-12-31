package com.qms.module.audit.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.AuditOutcome;
import lombok.Builder;
import lombok.Data;


@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AuditLogResponse {

    private Long        id;

    // ── Who ──────────────────────────────────────────────────
    private Long        userId;
    private String      username;
    private String      userFullName;
    private String      userDepartment;
    /** Round-M (2026-06-27) tester CC-Point-1 · Issue 2 — role list. */
    private String      userRole;
    /** Done by the BaserasTech support account; left out when not. */
    private Boolean     vendor;

    // ── What ─────────────────────────────────────────────────
    private AuditAction action;
    private AuditModule module;
    private String      entityType;
    private Long        entityId;
    private String      description;

    // ── Before / After ───────────────────────────────────────
    private String      oldValue;
    private String      newValue;

    // ── Outcome ──────────────────────────────────────────────
    private AuditOutcome outcome;
    private String       errorType;
    private String       errorMessage;

    // ── Network context ──────────────────────────────────────
    private String      ipAddress;
    /**
     * Round-M (2026-06-27) tester CC-Point-1 · Issue 2 — raw User-Agent
     * header. The Audit Trail frontend already renders a Browser column
     * that parses this string; it was empty because the DTO field was
     * missing.
     */
    private String      userAgent;
    private String      requestUri;
    private String      correlationId;
    private String      sessionId;
    /** Reason the signer gave (21 CFR Part 11 e-signature). */
    private String      signatureReason;
    /** What was signed. */
    private String      signatureMeaning;

    // ── Timing ───────────────────────────────────────────────
    private java.time.OffsetDateTime timestamp;
    private Long          durationMs;
}
