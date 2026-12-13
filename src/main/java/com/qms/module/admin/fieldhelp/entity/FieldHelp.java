package com.qms.module.admin.fieldhelp.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_field_help",
       uniqueConstraints = @UniqueConstraint(columnNames = {"module", "field_key"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FieldHelp extends BaseEntity {

    @Column(name = "module",     nullable = false, length = 40)  private String module;
    @Column(name = "field_key",  nullable = false, length = 120) private String fieldKey;
    @Column(name = "label",      length = 200)                    private String label;
    @Column(name = "help_text",  nullable = false, columnDefinition = "TEXT") private String helpText;

    @Column(name = "sort_order", nullable = false) @Builder.Default
    private Integer sortOrder = 0;

    @Column(name = "enabled", nullable = false) @Builder.Default
    private Boolean enabled = true;
}
