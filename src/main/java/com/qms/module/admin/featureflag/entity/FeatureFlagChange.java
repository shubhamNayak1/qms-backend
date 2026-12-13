package com.qms.module.admin.featureflag.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_feature_flag_change")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FeatureFlagChange extends BaseEntity {

    @Column(name = "flag_id", nullable = false) private Long flagId;

    @Column(name = "changed_at", nullable = false) private LocalDateTime changedAt;
    @Column(name = "changed_by_id")                 private Long          changedById;
    @Column(name = "changed_by_name", length = 150) private String        changedByName;

    @Column(name = "before_json", columnDefinition = "TEXT") private String beforeJson;
    @Column(name = "after_json",  columnDefinition = "TEXT") private String afterJson;
    @Column(name = "reason",      length = 400)              private String reason;
}
