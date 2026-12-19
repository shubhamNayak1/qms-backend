package com.qms.module.reports.custom.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Phase 4 Stage 11 — on-the-wire shape of a saved report's query.
 *
 * Stored as JSONB in qms_saved_report.definition. Every field is
 * validated server-side against CustomReportCompiler's allow-list
 * before any SQL is built. All values flow as JDBC parameters —
 * nothing from this object is string-concatenated into SQL.
 */
@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class SavedReportSpec {
    /** What the report is about — a ReportSources key (QMS, USERS, PERMISSIONS, DOCUMENTS, …). Null = QMS. */
    private String source;

    /** Column keys to include in the output, in display order. */
    private List<String> columns;

    /** Ordered WHERE clauses — AND semantics. */
    private List<Filter> filters;

    /** ORDER BY clauses, in order. */
    private List<Sort> sort;

    /** Row cap; compiler clamps to a hard max. */
    private Integer limit;

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Filter {
        /** Column key — must be on the allow-list. */
        private String field;
        /** Operator: EQ, NEQ, IN, NOT_IN, LIKE, GT, GTE, LT, LTE, BETWEEN, IS_NULL, IS_NOT_NULL. */
        private String op;
        /** Single-value ops (EQ/NEQ/LIKE/GT/GTE/LT/LTE). */
        private Object value;
        /** Multi-value ops (IN/NOT_IN/BETWEEN). */
        private List<Object> values;
    }

    @Data @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Sort {
        private String field;
        /** ASC | DESC — any other value falls back to ASC. */
        private String dir;
    }
}
