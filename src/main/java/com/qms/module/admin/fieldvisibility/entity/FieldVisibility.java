package com.qms.module.admin.fieldvisibility.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_field_visibility",
       uniqueConstraints = @UniqueConstraint(columnNames = {"record_type", "field_key", "role_name"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FieldVisibility extends BaseEntity {

    @Column(name = "record_type", nullable = false, length = 30)  private String recordType;
    @Column(name = "field_key",   nullable = false, length = 120) private String fieldKey;
    @Column(name = "role_name",   nullable = false, length = 80)  private String roleName;

    @Column(name = "visible",  nullable = false) @Builder.Default private boolean visible  = true;
    @Column(name = "editable", nullable = false) @Builder.Default private boolean editable = true;
}
