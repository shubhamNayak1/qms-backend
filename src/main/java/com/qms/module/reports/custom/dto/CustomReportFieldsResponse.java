package com.qms.module.reports.custom.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Catalog of available columns + operators for the custom-report
 * builder UI. Served from /api/v1/reports/custom/fields.
 */
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class CustomReportFieldsResponse {

    private List<Column> columns;
    private List<String> operators;
    private Integer defaultLimit;
    private Integer maxLimit;

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Column {
        private String key;
        private String label;
    }
}
