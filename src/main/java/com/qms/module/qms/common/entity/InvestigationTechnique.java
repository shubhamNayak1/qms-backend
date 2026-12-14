package com.qms.module.qms.common.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Stage 15A (Batch-7) — canonical investigation technique.
 *
 * Seeded by V110 with 10 rows (5-Why, Fishbone, FTA, FMEA, Pareto,
 * Kepner-Tregoe, Barrier, Root-Cause Tree, A3, PDCA). The Deviation's
 * Investigation tab picks ONE technique; FE renders the label, service
 * stores the code. Codes are stable since they are referenced in BI
 * aggregations and ERP exports.
 */
@Entity
@Table(name = "qms_investigation_technique")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class InvestigationTechnique {

    @Id
    @Column(name = "code", length = 40)
    private String code;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    @Column(name = "label", nullable = false, length = 160)
    private String label;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "active", nullable = false)
    private Boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
