package com.qms.module.security.settings.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_security_setting",
       uniqueConstraints = @UniqueConstraint(columnNames = "setting_key"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SecuritySetting extends BaseEntity {

    @Column(name = "setting_key",   nullable = false, length = 80)  private String settingKey;
    @Column(name = "setting_value", nullable = false, length = 200) private String settingValue;

    @Column(name = "label",       length = 200) private String label;
    @Column(name = "description", columnDefinition = "TEXT") private String description;

    @Column(name = "updated_by_id") private Long updatedById;
}
