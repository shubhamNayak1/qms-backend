package com.qms.module.reports.subscription.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 10D — a user's scheduled report subscription.
 *
 * The scheduler walks rows with enabled=TRUE and next_due_at ≤ now,
 * generates the matching report into a sibling ReportSubscriptionRun,
 * and emails the user a download link. last_run_at + next_due_at are
 * stamped after each run.
 */
@Entity
@Table(name = "qms_report_subscription")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReportSubscription extends BaseEntity {

    public enum ReportKind { QMS_LOG, QMS_SUMMARY, MGMT_REVIEW, SAVED_REPORT }
    public enum Format     { PDF, XLSX, CSV }
    public enum Cadence    { DAILY, WEEKLY, MONTHLY }

    @Column(name = "name", nullable = false, length = 160) private String name;
    @Column(name = "user_id", nullable = false)            private Long userId;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private Boolean enabled = Boolean.TRUE;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_kind", nullable = false, length = 30)
    private ReportKind reportKind;

    @Column(name = "record_type", length = 30) private String recordType;

    @Enumerated(EnumType.STRING)
    @Column(name = "format", nullable = false, length = 10)
    @Builder.Default
    private Format format = Format.PDF;

    @Enumerated(EnumType.STRING)
    @Column(name = "cadence", nullable = false, length = 10)
    private Cadence cadence;

    @Column(name = "day_of_week")  private Integer dayOfWeek;
    @Column(name = "day_of_month") private Integer dayOfMonth;
    @Column(name = "window_days")  private Integer windowDays;

    @Column(name = "last_run_at")              private LocalDateTime lastRunAt;
    @Column(name = "next_due_at", nullable=false) private LocalDateTime nextDueAt;

    // Phase 4 Stage 11 — pointer to a qms_saved_report row when
    // report_kind = SAVED_REPORT. Ignored for every other kind.
    @Column(name = "saved_report_id")          private Long savedReportId;
}
