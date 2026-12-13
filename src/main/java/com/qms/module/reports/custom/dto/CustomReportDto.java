package com.qms.module.reports.custom.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qms.module.reports.custom.entity.CustomReport;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CustomReportDto {
    private Long id;
    private String name;
    private String description;
    private Long ownerId;
    private Boolean shared;
    private SavedReportSpec definition;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String createdBy;
    private String updatedBy;

    public static CustomReportDto of(CustomReport r, SavedReportSpec spec) {
        return CustomReportDto.builder()
                .id(r.getId())
                .name(r.getName())
                .description(r.getDescription())
                .ownerId(r.getOwnerId())
                .shared(r.getShared())
                .definition(spec)
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .createdBy(r.getCreatedBy())
                .updatedBy(r.getUpdatedBy())
                .build();
    }
}
