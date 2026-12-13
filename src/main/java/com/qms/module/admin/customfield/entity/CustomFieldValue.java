package com.qms.module.admin.customfield.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_custom_field_value",
       uniqueConstraints = @UniqueConstraint(columnNames = {"record_type", "record_id", "field_key"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CustomFieldValue extends BaseEntity {

    @Column(name = "record_type", nullable = false, length = 30) private String recordType;
    @Column(name = "record_id",   nullable = false)              private Long   recordId;
    @Column(name = "field_key",   nullable = false, length = 80) private String fieldKey;

    @Column(name = "value_text", columnDefinition = "TEXT")      private String valueText;
}
