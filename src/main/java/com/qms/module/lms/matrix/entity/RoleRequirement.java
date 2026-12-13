package com.qms.module.lms.matrix.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "lms_role_requirement",
       uniqueConstraints = @UniqueConstraint(columnNames = {"role_id", "program_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RoleRequirement extends BaseEntity {

    @Column(name = "role_id",    nullable = false) private Long roleId;
    @Column(name = "program_id", nullable = false) private Long programId;

    @Column(name = "mandatory", nullable = false)
    @Builder.Default
    private boolean mandatory = true;

    @Column(name = "due_within_days") private Integer dueWithinDays;
    @Column(name = "notes", columnDefinition = "TEXT") private String notes;
}
