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

    /** Quality-record columns (kept for older clients). */
    private List<Column> columns;
    /** Every report type the caller may use, with its columns. */
    private List<SourceInfo> sources;
    private List<String> operators;
    private Integer defaultLimit;
    private Integer maxLimit;

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Column {
        private String key;
        private String label;
        /** TEXT | DATE | NUMBER */
        private String type;
        /** Values to offer as quick-filter choices (pick-list columns only). */
        private List<String> options;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class SourceInfo {
        private String key;
        private String label;
        private String area;
        private String description;
        private List<Column> columns;
        private List<String> defaultColumns;
        private String defaultSort;
    }
}
