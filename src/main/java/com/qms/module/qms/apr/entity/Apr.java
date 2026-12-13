package com.qms.module.qms.apr.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Phase 3 Block #4 — Annual Product Review row.
 * counts_json carries the aggregated counts at generate() time so later
 * list reads don't re-run the five module queries.
 */
@Entity
@Table(name = "qms_apr")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Apr extends BaseEntity {

    public enum Status { DRAFT, GENERATED, UNDER_REVIEW, APPROVED, REJECTED, CLOSED }

    @Column(name = "apr_number", nullable = false, unique = true, length = 30)
    private String aprNumber;

    @Column(name = "product_name", nullable = false, length = 200) private String productName;
    @Column(name = "period_from",  nullable = false)               private LocalDate periodFrom;
    @Column(name = "period_to",    nullable = false)               private LocalDate periodTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.DRAFT;

    @Column(name = "narrative",   columnDefinition = "TEXT") private String narrative;
    @Column(name = "counts_json", columnDefinition = "TEXT") private String countsJson;
    @Column(name = "pdf_ref",     length = 500)              private String pdfRef;

    @Column(name = "raised_by_id")                  private Long   raisedById;
    @Column(name = "raised_by_name", length = 150)  private String raisedByName;
    @Column(name = "approved_by_id")                private Long   approvedById;
    @Column(name = "approved_by_name", length = 150)private String approvedByName;

    @Column(name = "generated_at") private LocalDateTime generatedAt;
    @Column(name = "approved_at")  private LocalDateTime approvedAt;
    @Column(name = "closed_at")    private LocalDateTime closedAt;
}
