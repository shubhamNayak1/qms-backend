package com.qms.module.reports.custom.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class SaveCustomReportRequest {

    @NotBlank
    @Size(max = 160)
    private String name;

    @Size(max = 4000)
    private String description;

    private Boolean shared;

    @NotNull
    private SavedReportSpec definition;
}
