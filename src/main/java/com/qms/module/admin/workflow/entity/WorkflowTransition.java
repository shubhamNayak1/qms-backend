package com.qms.module.admin.workflow.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_workflow_transition",
       uniqueConstraints = @UniqueConstraint(columnNames = {"definition_id", "from_status", "to_status", "action_label"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class WorkflowTransition extends BaseEntity {

    @Column(name = "definition_id", nullable = false)              private Long   definitionId;
    @Column(name = "from_status",   nullable = false, length = 40) private String fromStatus;
    @Column(name = "to_status",     nullable = false, length = 40) private String toStatus;
    @Column(name = "action_label",  nullable = false, length = 80) private String actionLabel;
    @Column(name = "role_gate",     length = 200)                   private String roleGate;
    @Column(name = "expression",    length = 500)                   private String expression;

    @Column(name = "require_esign", nullable = false) @Builder.Default
    private boolean requireEsign = false;

    @Column(name = "sort_order", nullable = false) @Builder.Default
    private Integer sortOrder = 0;
}
