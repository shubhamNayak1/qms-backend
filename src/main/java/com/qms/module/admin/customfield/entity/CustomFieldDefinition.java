package com.qms.module.admin.customfield.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "qms_custom_field_definition",
       uniqueConstraints = @UniqueConstraint(columnNames = {"record_type", "field_key"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CustomFieldDefinition extends BaseEntity {

    public enum DataType { STRING, TEXT, NUMBER, BOOLEAN, DATE, DATETIME, PICKLIST, MULTIPICKLIST }

    @Column(name = "record_type", nullable = false, length = 30)  private String recordType;
    @Column(name = "field_key",   nullable = false, length = 80)  private String fieldKey;
    @Column(name = "label",       nullable = false, length = 160) private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "data_type", nullable = false, length = 20)
    @Builder.Default
    private DataType dataType = DataType.STRING;

    @Column(name = "required", nullable = false) @Builder.Default private boolean required = false;
    @Column(name = "enabled",  nullable = false) @Builder.Default private boolean enabled  = true;

    @Column(name = "sort_order", nullable = false) @Builder.Default private Integer sortOrder = 0;

    @Column(name = "help_text",     columnDefinition = "TEXT") private String  helpText;
    @Column(name = "options_json",  columnDefinition = "TEXT") private String  optionsJson;
    @Column(name = "regex_pattern", length = 400)              private String  regexPattern;
    @Column(name = "min_value")                                 private BigDecimal minValue;
    @Column(name = "max_value")                                 private BigDecimal maxValue;
}
