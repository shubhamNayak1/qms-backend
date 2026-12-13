package com.qms.module.qms.qrm.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Phase 3 Block #3 — mitigation / control against a risk. Multiple rows
 * per risk let the register show the "existing controls" + "proposed
 * mitigations" + "implemented mitigations" fan-out cleanly.
 */
@Entity
@Table(name = "qms_risk_control")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RiskControl extends BaseEntity {

    public enum Kind { EXISTING, PROPOSED, IMPLEMENTED }

    @Column(name = "risk_id", nullable = false) private Long riskId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    @Builder.Default
    private Kind kind = Kind.EXISTING;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "owner_name", length = 150) private String ownerName;
    @Column(name = "due_date")                 private LocalDate due;
    @Column(name = "completed_at")             private LocalDateTime completedAt;

    @Column(name = "post_severity")      private Integer postSeverity;
    @Column(name = "post_occurrence")    private Integer postOccurrence;
    @Column(name = "post_detectability") private Integer postDetectability;
    @Column(name = "post_rpn")           private Integer postRpn;
}
