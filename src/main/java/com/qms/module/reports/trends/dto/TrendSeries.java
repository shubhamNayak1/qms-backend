package com.qms.module.reports.trends.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * Phase 3 Block #9 — one trend series ready for a chart.
 * Each sub-view (CAPA / Deviation / Incident / CC / Complaint / Action
 * Plan / EC / OOS / OOT) returns a TrendResponse of named series bucketed
 * by period.
 */
@Data
@Builder
public class TrendSeries {
    private String        name;        // e.g. "Opened", "Closed", "Overdue"
    private List<Point>   points;
    private String        colorHint;   // optional theme-token key the FE may use

    @Data
    @AllArgsConstructor
    public static class Point {
        private LocalDate date;      // bucket start date
        private long      value;
    }
}
