package com.qms.module.qms.qrm.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Phase 3 Block #3 — periodic review audit on a risk. One row per review
 * cycle; next_review_date on the parent risk gets stamped forward on
 * each save.
 */
@Entity
@Table(name = "qms_risk_review")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RiskReview extends BaseEntity {

    public enum Outcome { UNCHANGED, RESCORED, MITIGATION_UPDATED, ACCEPTED, REOPENED, CLOSED }

    @Column(name = "risk_id", nullable = false)         private Long          riskId;
    @Column(name = "reviewed_at", nullable = false)     private LocalDateTime reviewedAt;
    @Column(name = "reviewed_by_id")                    private Long          reviewedById;
    @Column(name = "reviewed_by_name", length = 150)    private String        reviewedByName;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private Outcome outcome;

    @Column(name = "narrative", columnDefinition = "TEXT") private String    narrative;
    @Column(name = "next_review_date")                      private LocalDate nextReviewDate;
}
