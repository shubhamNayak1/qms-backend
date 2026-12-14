package com.qms.module.qms.common.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Stage 15A (Batch-6) — canonical root-cause category.
 *
 * Seeded by V109 with 32 rows grouped under six families (Man, Machine,
 * Material, Method, Measurement, Environment). CAPA records pick one or
 * more of these codes; the catalogue is read-only from the API — admins
 * can toggle {@code active} but should NOT rename codes, since they are
 * referenced by historical reports.
 */
@Entity
@Table(name = "qms_root_cause_category")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RootCauseCategory {

    @Id
    @Column(name = "code", length = 40)
    private String code;

    @Column(name = "family", nullable = false, length = 20)
    private String family;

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
