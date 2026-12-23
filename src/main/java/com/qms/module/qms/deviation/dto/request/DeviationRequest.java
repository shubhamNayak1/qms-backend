package com.qms.module.qms.deviation.dto.request;

import com.qms.module.qms.common.dto.request.QmsBaseRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Schema(description = "Request body for creating or updating a Deviation record")
public class DeviationRequest extends QmsBaseRequest {

    @Schema(description = "Parent Incident id (every Deviation originates from an Incident where deviation_required = TRUE)")
    private Long parentIncidentId;

    @Schema(example = "Unplanned", description = "Planned or Unplanned")
    private String deviationType;

    @Schema(example = "First", description = "Shift — General / First / Second / Night")
    private String shift;

    @Schema(example = "Email", description = "How the deviation was reported — Verbal / Email / Telephonic")
    private String modeOfIntimation;

    @Schema(description = "When the observation happened — must be within 24 hours of record creation")
    private LocalDateTime observationDate;

    @Schema(example = "BATCH-2024-001", description = "Affected product batch/lot number")
    private String productBatch;

    @Schema(example = "Filling Line 3")
    private String processArea;

    private String  impactAssessment;
    private Boolean capaRequired;
    private String  capaReference;

    @Schema(description = "CAPA record number stamped at HOD Assessment when CAPA Required = TRUE")
    private String  linkedCapaNumber;

    private Boolean regulatoryReportable;

    @Schema(description = "Set at the 2nd QA Review pass — routes through PENDING_SITE_HEAD when true")
    private Boolean siteHeadRequired;

    @Schema(description = "Set at the 2nd QA Review pass — routes through PENDING_CUSTOMER_COMMENT (parallel with RA) when true")
    private Boolean customerCommentRequired;
    private Boolean regulatorySubmissionRequired;
    private String  regulatorySubmissionReference;

    @Schema(description = "Closure cover-sheet narrative captured at PENDING_VERIFICATION")
    private String  investigationSummary;

    // Stage 15A (Batch-7) — investigator picks a technique from the V110 catalogue.
    private String  investigationTechniqueCode;

    // P1 · Batch-3 — all batches screened for the same excursion.
    private String  impactedBatches;

    // P1 · Batch-7 — explicit reference fields + Area-Incharge flag.
    private String  batchNumber;
    private String  arNumber;
    private String  equipmentNo;
    private String  documentNo;
    private Boolean investigationRequired;
    // P1 · Batch-11 — Investigation phase.
    private String  investigationPhase;

    // Phase 4 Stage 7B — Deviation Impact taxonomy (shared with CC).
    private String qualitySystemCode;
    private String impactSubtypeCode;

    // Phase 4 Stage 7D — repeat-record linking.
    @Schema(description = "Parent Deviation id when this one recurs (same batch/area/failure mode)")
    private Long repeatOfDeviationId;

    @Schema(description = "Parent Deviation record number (denormalised; auto-filled on link set)")
    private String repeatOfDeviationNumber;

    @Schema(description = "True when this Deviation is flagged as a repeat (escalation hint)")
    private Boolean isRepeat;

    // Phase 4 Stage 7D — Critical deviation QRM gate.
    @Schema(description = "QRM required flag — set automatically for Critical category; closure is blocked without a QRM reference")
    private Boolean qrmRequired;

    @Schema(description = "QRM document reference — mandatory for Critical deviations at closure")
    private String qrmReference;

    @Schema(description = "QRM outcome narrative — mandatory for Critical deviations at closure")
    private String qrmOutcome;

    @Schema(description = "When the QRM was completed")
    private LocalDateTime qrmCompletedAt;
}
