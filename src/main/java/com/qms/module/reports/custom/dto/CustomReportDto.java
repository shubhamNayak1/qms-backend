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
    /** Owner's display name (filled in by the list). */
    private String ownerName;
    /** True when the caller may change or delete the report. */
    private Boolean canEdit;
    private Boolean shared;
    /** Switched off: kept, listed for its owner, cannot be run until enabled. */
    private boolean disabled;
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
                .disabled(Boolean.TRUE.equals(r.getIsDeleted()))
                .definition(spec)
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .createdBy(r.getCreatedBy())
                .updatedBy(r.getUpdatedBy())
                .build();
    }
}
