package com.qms.module.lms.matrix.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "lms_user_requirement",
       uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "program_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserRequirement extends BaseEntity {

    public enum Source { ROLE, MANUAL, SOP_REVISION }
    public enum Status { PENDING, IN_PROGRESS, COMPLETED, OVERDUE, WAIVED }

    @Column(name = "user_id",    nullable = false) private Long userId;
    @Column(name = "program_id", nullable = false) private Long programId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    @Builder.Default
    private Source source = Source.ROLE;

    @Column(name = "source_role_id") private Long sourceRoleId;
    @Column(name = "due_by")         private LocalDate     dueBy;
    @Column(name = "completed_at")   private LocalDateTime completedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.PENDING;
}
