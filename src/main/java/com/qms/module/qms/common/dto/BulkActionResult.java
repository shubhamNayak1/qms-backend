package com.qms.module.qms.common.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Block #27 — per-row outcome of a bulk action. The driver service
 * accumulates one Row per attempted id so the frontend can show a green
 * row for every success and a red row for every failure in one dialog
 * instead of all-or-nothing.
 */
@Data
@Builder
public class BulkActionResult {
    @Builder.Default
    private List<Row> rows = new ArrayList<>();
    private int succeeded;
    private int failed;

    public void add(Long id, boolean ok, String message) {
        rows.add(new Row(id, ok, message));
        if (ok) succeeded++; else failed++;
    }

    @Data
    @AllArgsConstructor
    public static class Row {
        private Long    id;
        private boolean success;
        private String  message;
    }
}
