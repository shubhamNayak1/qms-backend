package com.qms.module.reports.subscription.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 10D — one row per generated report run.
 *
 * body is stored inline so an on-prem deploy without S3 still serves
 * the download. For a full outbox pattern a FAILED row records the
 * error_message and leaves body NULL; the scheduler never retries a
 * FAILED run — the user can re-trigger via the manual run-now endpoint.
 */
@Entity
@Table(name = "qms_report_subscription_run")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReportSubscriptionRun extends BaseEntity {

    public enum Status { GENERATED, EMAILED, FAILED }

    @Column(name = "subscription_id", nullable = false)
    private Long subscriptionId;

    @Column(name = "generated_at", nullable = false)
    private LocalDateTime generatedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private Status status;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "size_bytes")  private Integer sizeBytes;
    @Column(name = "mime_type", length = 80) private String mimeType;

    // No @Lob: on PostgreSQL it maps byte[] to a large-object id, which a BYTEA column refuses.
    // The list endpoint returns runs without the file; the download endpoint serves it.
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "body")
    private byte[] body;
}
