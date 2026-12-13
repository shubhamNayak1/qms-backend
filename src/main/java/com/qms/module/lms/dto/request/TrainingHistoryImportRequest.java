package com.qms.module.lms.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * Phase 4 Stage 8E (TM-35) — DOJ training-history import payload.
 *
 * Each record is a legally-recognised proof of training the user
 * completed before the system was in use (classroom roster, paper
 * certificate etc.). The server creates one COMPLETED enrollment
 * per record, marks it isBackdated=true, and stamps the importedFrom
 * label so the batch can be audited and, if needed, rolled back.
 */
@Data
@Schema(description = "DOJ training-history import batch (TM-35)")
public class TrainingHistoryImportRequest {

    @Schema(example = "DOJ-IMPORT-2026-12", description = "Audit label — carried on every created record")
    @NotBlank @Size(max = 120)
    private String batchLabel;

    @NotEmpty
    @Valid
    private List<HistoryRecord> records;

    @Data
    @Schema(description = "One past training record")
    public static class HistoryRecord {

        @NotBlank @Size(max = 64)
        @Schema(example = "SOP-001", description = "Training program code")
        private String programCode;

        @NotNull
        @Schema(example = "2024-05-12", description = "Date the training was originally completed")
        private LocalDate completedOn;

        @Schema(example = "88", description = "Score percentage on original attempt (optional)")
        private Integer scorePercent;

        @Size(max = 1000)
        @Schema(example = "Classroom roster signed by QA on 2024-05-12")
        private String notes;
    }
}
