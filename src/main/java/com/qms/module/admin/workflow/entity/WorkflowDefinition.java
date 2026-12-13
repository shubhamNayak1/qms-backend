package com.qms.module.admin.workflow.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_workflow_definition",
       uniqueConstraints = @UniqueConstraint(columnNames = {"record_type", "version"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class WorkflowDefinition extends BaseEntity {

    @Column(name = "record_type", nullable = false, length = 30) private String  recordType;
    @Column(name = "version",     nullable = false)              private Integer version;
    @Column(name = "name",        nullable = false, length = 160) private String name;

    @Column(name = "is_active", nullable = false) @Builder.Default
    private boolean active = false;

    @Column(name = "narrative", columnDefinition = "TEXT")  private String narrative;

    @Column(name = "activated_at")                           private LocalDateTime activatedAt;
    @Column(name = "activated_by_id")                        private Long          activatedById;
    @Column(name = "activated_by_name", length = 150)        private String        activatedByName;
}
