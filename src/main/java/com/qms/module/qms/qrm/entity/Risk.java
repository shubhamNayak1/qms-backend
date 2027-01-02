package com.qms.module.qms.qrm.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

/**
 * Phase 3 Block #3 — ICH Q9 risk register row.
 *
 * RPN and risk_level are maintained server-side on every write so the
 * list/report queries avoid recomputing. Scoring bands:
 *   LOW       rpn 1-24
 *   MEDIUM    rpn 25-49
 *   HIGH      rpn 50-99
 *   CRITICAL  rpn 100-125
 */
@Entity
@Table(name = "qms_risk")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Risk extends BaseEntity {

    public enum RiskSource { INTERNAL, REGULATORY, SUPPLIER, CUSTOMER, ENVIRONMENTAL }
    public enum RiskLevel  { LOW, MEDIUM, HIGH, CRITICAL }
    public enum Status     { OPEN, MITIGATING, ACCEPTED, CLOSED }

    @Column(name = "risk_number", nullable = false, unique = true, length = 30)
    private String riskNumber;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "process_area", length = 160) private String processArea;
    @Column(name = "product_name", length = 200) private String productName;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_source", nullable = false, length = 30)
    @Builder.Default
    private RiskSource riskSource = RiskSource.INTERNAL;

    @Column(name = "severity",      nullable = false) private Integer severity;
    @Column(name = "occurrence",    nullable = false) private Integer occurrence;
    @Column(name = "detectability", nullable = false) private Integer detectability;
    @Column(name = "rpn",           nullable = false) private Integer rpn;
    /** The highest score the risk ever had. */
    @Column(name = "peak_rpn",      nullable = false) private Integer peakRpn;
    /** Who entered the scores that count now. */
    @Column(name = "scored_by_id")                    private Long    scoredById;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 10)
    @Builder.Default
    private RiskLevel riskLevel = RiskLevel.LOW;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.OPEN;

    @Column(name = "owner_id")                  private Long   ownerId;
    @Column(name = "owner_name", length = 150)  private String ownerName;
    @Column(name = "department_id")             private Long   departmentId;

    @Column(name = "source_record_type", length = 30) private String sourceRecordType;
    @Column(name = "source_record_id")                private Long   sourceRecordId;

    @Column(name = "review_frequency_months") private Integer reviewFrequencyMonths;
    @Column(name = "next_review_date")         private LocalDate nextReviewDate;
}
