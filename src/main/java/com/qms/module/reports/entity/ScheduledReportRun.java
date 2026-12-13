package com.qms.module.reports.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Block #21 — one row per fire of a ScheduledReport. file_ref points at the
 * stored artifact (local / S3 key) once the runner produces one.
 */
@Entity
@Table(name = "scheduled_report_runs",
       indexes = @Index(name = "idx_srr_report_recent",
                        columnList = "scheduled_report_id,started_at DESC"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ScheduledReportRun extends BaseEntity {

    public enum Status { PENDING, RUNNING, DONE, FAILED }

    @Column(name = "scheduled_report_id", nullable = false)
    private Long scheduledReportId;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private Status status;

    @Column(name = "file_ref", length = 500)
    private String fileRef;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;
}
