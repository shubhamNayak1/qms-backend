package com.qms.module.reports.mgmtreview.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Phase 4 Stage 10B — one row per generated Management Review KPI pack.
 *
 * summaryJson carries the headline KPIs so the list page can render chips
 * without re-opening the PDF; the pdf_ref column holds the row id of the
 * sibling qms_management_review_blob row that streams the actual bytes on
 * download.
 */
@Entity
@Table(name = "qms_management_review")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ManagementReview extends BaseEntity {

    public enum Kind { MONTHLY, QUARTERLY, AD_HOC }

    @Column(name = "report_number", nullable = false, unique = true, length = 40)
    private String reportNumber;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "period_from", nullable = false) private LocalDate periodFrom;
    @Column(name = "period_to",   nullable = false) private LocalDate periodTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    @Builder.Default
    private Kind kind = Kind.MONTHLY;

    @Column(name = "summary_json", columnDefinition = "TEXT")
    private String summaryJson;

    @Column(name = "pdf_ref", length = 500)
    private String pdfRef;

    @Column(name = "generated_at", nullable = false) private LocalDateTime generatedAt;
    @Column(name = "generated_by_id")                private Long   generatedById;
    @Column(name = "generated_by_name", length=150)  private String generatedByName;
}
