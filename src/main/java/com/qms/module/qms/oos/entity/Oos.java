package com.qms.module.qms.oos.entity;

import com.qms.common.base.BaseEntity;
import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Phase 3 Block #1 — Out-of-Specification lab investigation record.
 *
 * Does not extend QmsRecord because OOS only uses a slim subset of the
 * shared QMS columns and carries four phase-specific narrative fields
 * plus an outcome enum. Transitions are driven from OosService with
 * direct audit writes rather than going through QmsWorkflowEngine,
 * matching how every QMS sub-module owns its own workflow nuance.
 */
@Entity
@Table(name = "qms_oos")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Oos extends BaseEntity {

    public enum OosPhase { IA_PRELIMINARY, IB_LAB_INVESTIGATION, II_FULL_INVESTIGATION, III_RETESTING }
    public enum OosOutcome { INVALIDATED, CONFIRMED_OOS, INCONCLUSIVE }

    @Column(name = "record_number", nullable = false, unique = true, length = 30)
    private String recordNumber;

    @Column(name = "record_type", nullable = false, length = 30, updatable = false)
    @Builder.Default
    private String recordType = "OOS";

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private QmsStatus status = QmsStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 20)
    @Builder.Default
    private Priority priority = Priority.MEDIUM;

    @Column(name = "assigned_to_id")        private Long   assignedToId;
    @Column(name = "assigned_to_name")      private String assignedToName;
    @Column(name = "raised_by_id")          private Long   raisedById;
    @Column(name = "raised_by_name")        private String raisedByName;
    @Column(name = "department_id")         private Long   departmentId;
    @Column(name = "department_name")       private String departmentName;

    @Column(name = "raised_date")           private LocalDate raisedDate;
    @Column(name = "due_date")              private LocalDate dueDate;
    @Column(name = "closed_at")             private LocalDateTime closedAt;

    // ── Lab / product fields ───────────────────────────────

    @Column(name = "product_name", nullable = false, length = 200)
    private String productName;

    @Column(name = "batch_number", nullable = false, length = 80)
    private String batchNumber;

    @Column(name = "test_name", nullable = false, length = 200)
    private String testName;

    @Column(name = "test_method",    length = 200) private String testMethod;
    @Column(name = "specification",  length = 200) private String specification;
    @Column(name = "observed_result",length = 200) private String observedResult;
    @Column(name = "sample_reference", length = 120) private String sampleReference;
    @Column(name = "analyst_id")                    private Long   analystId;
    @Column(name = "analyst_name", length = 150)    private String analystName;
    @Column(name = "lims_reference", length = 120)  private String limsReference;

    // ── Phase workflow ────────────────────────────────────

    @Enumerated(EnumType.STRING)
    @Column(name = "oos_phase", nullable = false, length = 30)
    @Builder.Default
    private OosPhase oosPhase = OosPhase.IA_PRELIMINARY;

    @Column(name = "phase_ia_narrative",   columnDefinition = "TEXT") private String phaseIaNarrative;
    @Column(name = "phase_ib_narrative",   columnDefinition = "TEXT") private String phaseIbNarrative;
    @Column(name = "phase_ii_narrative",   columnDefinition = "TEXT") private String phaseIiNarrative;
    @Column(name = "phase_iii_narrative",  columnDefinition = "TEXT") private String phaseIiiNarrative;

    @Enumerated(EnumType.STRING)
    @Column(name = "oos_outcome", length = 30)
    private OosOutcome oosOutcome;

    @Column(name = "outcome_justification", columnDefinition = "TEXT")
    private String outcomeJustification;

    @Column(name = "linked_capa_id")
    private Long linkedCapaId;
}
