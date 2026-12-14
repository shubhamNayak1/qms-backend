package com.qms.module.qms.capa.dto.request;

import com.qms.module.qms.common.dto.request.QmsBaseRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
@Schema(description = "Request body for creating or updating a CAPA record")
public class CapaRequest extends QmsBaseRequest {

    @Schema(example = "NEW", description = "NEW or EXISTING (existing = raised against an Incident / Deviation / CC / MC)")
    private String capaOrigin;

    @Schema(description = "Parent record type when capaOrigin = EXISTING: INCIDENT / DEVIATION / CHANGE_CONTROL / MARKET_COMPLAINT")
    private String parentRecordType;

    @Schema(description = "Parent record id when capaOrigin = EXISTING")
    private Long parentRecordId;

    @Schema(description = "Parent record number (denormalised for cross-link UI)")
    private String parentRecordNumber;

    @Schema(example = "Audit", description = "What triggered this CAPA: Audit, Complaint, Deviation, Inspection, Internal")
    private String source;

    @Schema(example = "Corrective", description = "CAPA type: Corrective / Preventive / Both")
    private String capaType;

    @Schema(example = "SOP-QA-012", description = "SOP / protocol / spec the CAPA traces back to")
    private String referenceDocumentNo;

    @Schema(example = "Paracetamol 500 mg", description = "Product the CAPA protects")
    private String productName;

    @Schema(example = "BATCH-2026-114", description = "Specific batch impacted (optional)")
    private String batchNumber;

    @Schema(description = "Description of preventive measures to be taken")
    private String preventiveAction;

    @Schema(description = "Corrective action narrative (companion to preventiveAction — paired columns replace the legacy single-field overload)")
    private String correctiveAction;

    @Schema(description = "Interim controls / immediate containment put in place before the CAPA is executed")
    private String interimControls;

    @Schema(description = "Mandatory when target completion date > 30 days from today — justification narrative")
    private String tcdJustification;

    // Phase 4 Stage 7F — root cause.
    @Schema(description = "Narrative of the identified root cause (captured during investigation)")
    private String rootCauseNarrative;

    @Schema(description = "Category suggested by root-cause analysis (Critical/Major/Minor)")
    private String rootCauseCategory;

    @Schema(description = "Stage 15A (Batch-6) — comma-separated codes from qms_root_cause_category "
                        + "(e.g. 'MAN_FOLLOW_SOP,MAT_SUPPLIER_QUALITY'). Service mirrors the first code "
                        + "into rootCauseCategory for back-compat.")
    private String rootCauseCategoryCodes;

    // Stage 15A (Batch-8) — QRM linkage (mirrors Deviation).
    @Schema(description = "True when a QRM is required as part of the CAPA justification.")
    private Boolean qrmRequired;
    @Schema(description = "Free-text reference to the QRM document (e.g. QRM-2026-042).")
    private String  qrmReference;
    @Schema(description = "QA Reviewer's note on the QRM outcome once the QRM is signed off.")
    private String  qrmOutcome;
    @Schema(description = "Timestamp when the referenced QRM completed externally.")
    private java.time.LocalDateTime qrmCompletedAt;

    @Schema(description = "Set at the 2nd QA Review pass — routes through PENDING_SITE_HEAD when true")
    private Boolean siteHeadRequired;

    @Schema(description = "QA Reviewer narrative captured at PENDING_VERIFICATION_REVIEW")
    private String verificationReviewComment;

    @Schema(description = "Date on which effectiveness will be verified")
    private LocalDate effectivenessCheckDate;

    @Schema(description = "MONTHLY / QUARTERLY / SEMI_ANNUAL / ANNUAL — set at CLOSED by Head QA")
    private String assessmentFrequency;

    @Schema(description = "Number of scheduled effectiveness assessments")
    private Integer assessmentCount;

    @Schema(description = "Reference to a linked deviation record, e.g. DEV-202404-0003 (legacy — prefer parentRecordType/Number)")
    private String linkedDeviationNumber;
}
