package com.qms.module.qms.capa.ec.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 7F — one answer to one EC question on one assessment cycle.
 *
 * The pair (assessment_id, question_code) is unique — a QA Reviewer gets
 * exactly one row per question per cycle. {@link #answer} is "YES", "NO"
 * or "N_A"; {@link #remark} is a free-text narrative.
 */
@Entity
@Table(
    name = "qms_capa_ec_answer",
    uniqueConstraints = @UniqueConstraint(
        name = "uq_capa_ec_answer_assess_q",
        columnNames = {"assessment_id", "question_code"}),
    indexes = @Index(name = "idx_qca_ec_answer_assess", columnList = "assessment_id")
)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CapaEcAnswer extends BaseEntity {

    @Column(name = "assessment_id", nullable = false)
    private Long assessmentId;

    @Column(name = "question_code", length = 40, nullable = false)
    private String questionCode;

    /** YES / NO / N_A. */
    @Column(name = "answer", length = 10)
    private String answer;

    @Column(name = "remark", columnDefinition = "TEXT")
    private String remark;

    @Column(name = "answered_by_id")
    private Long answeredById;

    @Column(name = "answered_by_name", length = 150)
    private String answeredByName;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;
}
