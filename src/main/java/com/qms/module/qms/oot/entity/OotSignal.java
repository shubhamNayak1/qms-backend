package com.qms.module.qms.oot.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Phase 3 Block #2 — one row per trend signal. Early-warning signals link
 * optionally to the OOS / Deviation / CAPA raised in response so a single
 * trend row can be followed to the resulting investigation.
 */
@Entity
@Table(name = "qms_oot_signal")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class OotSignal extends BaseEntity {

    public enum SignalKind { ABOVE_UCL, BELOW_LCL, RUN_ABOVE_TARGET, RUN_BELOW_TARGET, CUSUM_DRIFT }
    public enum Severity   { INFO, WARNING, CRITICAL }

    @Column(name = "rule_id", nullable = false) private Long ruleId;

    @Column(name = "product_name", nullable = false, length = 200) private String productName;
    @Column(name = "test_name",    nullable = false, length = 200) private String testName;
    @Column(name = "batch_number", length = 80)                     private String batchNumber;
    @Column(name = "sample_ref",   length = 120)                    private String sampleRef;

    @Column(name = "observed_value", nullable = false, precision = 16, scale = 6)
    private BigDecimal observedValue;

    @Column(name = "observed_at", nullable = false)
    private LocalDateTime observedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "signal_kind", nullable = false, length = 30)
    private SignalKind signalKind;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    @Builder.Default
    private Severity severity = Severity.WARNING;

    @Column(name = "narrative", columnDefinition = "TEXT") private String narrative;

    @Column(name = "linked_oos_id")       private Long linkedOosId;
    @Column(name = "linked_deviation_id") private Long linkedDeviationId;
    @Column(name = "linked_capa_id")      private Long linkedCapaId;
    /** Filled for the list; null when there is none or it was cancelled. */
    @Transient                            private String linkedCapaNumber;

    @Column(name = "acknowledged_at")     private LocalDateTime acknowledgedAt;
    @Column(name = "acknowledged_by_name", length = 150) private String acknowledgedByName;
    @Column(name = "acknowledged_by")     private Long          acknowledgedBy;

    public String getNumber() { return getId() == null ? null : "OOT-" + getId(); }
}
