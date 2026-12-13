package com.qms.module.reports.trends.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
@Builder
public class TrendResponse {
    private String             view;       // e.g. "capa", "deviation", "oos", …
    private LocalDate          from;
    private LocalDate          to;
    private String             bucket;     // "month" | "week"
    private List<TrendSeries>  series;
    private List<String>       bucketLabels;
}
