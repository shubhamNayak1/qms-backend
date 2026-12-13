package com.qms.module.qms.changecontrol.cft.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 7E — Cross-Functional Team master.
 *
 * Predefined rosters QA Reviewers can pick when inviting departments
 * for comment on a Change Control. {@link #memberDepartmentIds} holds
 * the CSV of department ids that make up the roster. The downstream
 * dept-comment fan-out still works off the per-record
 * QmsDepartmentComment rows the UI writes; this master is the "which
 * depts does TECHNICAL_CFT mean today" lookup table.
 */
@Entity
@Table(name = "qms_cft_group")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CftGroup {

    @Id
    @Column(name = "code", length = 40)
    private String code;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** CSV of qms_departments.id values — "3,7,12". */
    @Column(name = "member_department_ids", length = 1000)
    private String memberDepartmentIds;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    @Column(name = "sort_order")
    @Builder.Default
    private Integer sortOrder = 100;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
