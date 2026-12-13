package com.qms.module.qms.oot.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * Phase 3 Block #2 — statistical monitoring rule for one (product, test).
 * UCL / LCL may be left null for data-driven rules (NELSON_RUN8, CUSUM)
 * that compute limits from the rolling window instead of using fixed ones.
 */
@Entity
@Table(name = "qms_oot_rule")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class OotRule extends BaseEntity {

    public enum RuleKind { SHEWHART_3SIGMA, NELSON_RUN8, CUSUM, STATIC_LIMITS }

    @Column(name = "product_name", nullable = false, length = 200) private String productName;
    @Column(name = "test_name",    nullable = false, length = 200) private String testName;

    @Column(name = "ucl",          precision = 16, scale = 6) private BigDecimal ucl;
    @Column(name = "lcl",          precision = 16, scale = 6) private BigDecimal lcl;
    @Column(name = "target_value", precision = 16, scale = 6) private BigDecimal targetValue;

    @Column(name = "window_days", nullable = false)
    @Builder.Default
    private Integer windowDays = 90;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_kind", nullable = false, length = 30)
    @Builder.Default
    private RuleKind ruleKind = RuleKind.SHEWHART_3SIGMA;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;
}
