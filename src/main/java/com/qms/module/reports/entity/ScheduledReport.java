package com.qms.module.reports.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Block #21 — one row per user-configured scheduled report. A separate
 * tick-level scheduler (ScheduledReportRunner) walks the enabled rows and
 * fires anything whose next_run_at is in the past.
 */
@Entity
@Table(name = "scheduled_reports")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ScheduledReport extends BaseEntity {

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    /** CAPA_SUMMARY, DEVIATION_SUMMARY, DASHBOARD, LMS_COMPLIANCE, … */
    @Column(name = "report_type", nullable = false, length = 80)
    private String reportType;

    /** Spring 6-field cron: "sec min hour dom month dow". */
    @Column(name = "cron_expression", nullable = false, length = 80)
    private String cronExpression;

    /** Comma-separated usernames or emails to deliver the report to. */
    @Column(name = "recipients", nullable = false, columnDefinition = "TEXT")
    private String recipients;

    @Column(name = "params_json", columnDefinition = "TEXT")
    private String paramsJson;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(name = "last_run_at")
    private LocalDateTime lastRunAt;

    @Column(name = "next_run_at")
    private LocalDateTime nextRunAt;
}
