package com.qms.module.admin.featureflag.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_feature_flag",
       uniqueConstraints = @UniqueConstraint(columnNames = "flag_key"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FeatureFlag extends BaseEntity {

    public enum RolloutStrategy { GLOBAL, TARGETED, PERCENTAGE }

    @Column(name = "flag_key",    nullable = false, length = 80)  private String flagKey;
    @Column(name = "label",       nullable = false, length = 160) private String label;
    @Column(name = "description", columnDefinition = "TEXT")      private String description;

    @Column(name = "enabled", nullable = false) @Builder.Default private boolean enabled = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "rollout_strategy", nullable = false, length = 20)
    @Builder.Default
    private RolloutStrategy rolloutStrategy = RolloutStrategy.GLOBAL;

    @Column(name = "rollout_percent") private Integer rolloutPercent;

    @Column(name = "target_user_ids_json",   columnDefinition = "TEXT") private String targetUserIdsJson;
    @Column(name = "target_role_names_json", columnDefinition = "TEXT") private String targetRoleNamesJson;
    @Column(name = "target_site_ids_json",   columnDefinition = "TEXT") private String targetSiteIdsJson;

    @Column(name = "environment_scope", length = 40) @Builder.Default private String environmentScope = "ALL";
}
