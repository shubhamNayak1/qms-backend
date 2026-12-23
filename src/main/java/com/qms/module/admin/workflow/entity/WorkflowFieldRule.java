package com.qms.module.admin.workflow.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/** One form field's setting on one step of a workflow version. */
@Entity
@Table(name = "qms_workflow_field_rule",
       uniqueConstraints = @UniqueConstraint(columnNames = {"definition_id", "status", "field_key"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class WorkflowFieldRule extends BaseEntity {

    @Column(name = "definition_id", nullable = false)             private Long    definitionId;
    @Column(name = "status",        nullable = false, length = 40) private String status;
    @Column(name = "field_key",     nullable = false, length = 80) private String fieldKey;
    @Column(name = "visible",       nullable = false)             private boolean visible;
    @Column(name = "required",      nullable = false)             private boolean required;
}
