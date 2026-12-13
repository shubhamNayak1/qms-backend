package com.qms.module.qms.capa.ec.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 7F — Effectiveness Check 12-point questionnaire master.
 *
 * Seeded by V90 with the canonical 12 questions from the TRackQS /
 * regulator reference deck. Admin UI (later) can toggle {@link #active}
 * or add house questions. Keyed by {@link #code} so answers never
 * break when the question text is edited.
 */
@Entity
@Table(name = "qms_capa_ec_question")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CapaEcQuestion {

    @Id
    @Column(name = "code", length = 40)
    private String code;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    @Column(name = "question", columnDefinition = "TEXT", nullable = false)
    private String question;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
