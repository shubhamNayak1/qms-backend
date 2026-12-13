package com.qms.module.qms.equipment.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "qms_equipment_event")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EquipmentEvent extends BaseEntity {

    public enum Kind    { IQ, OQ, PQ, CALIBRATION, PM, REPAIR, DECOMMISSION }
    public enum Outcome { PASS, FAIL, DEVIATION }

    @Column(name = "equipment_id", nullable = false) private Long equipmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private Kind kind;

    @Column(name = "performed_at", nullable = false)      private LocalDateTime performedAt;
    @Column(name = "performed_by_id")                      private Long performedById;
    @Column(name = "performed_by_name", length = 150)      private String performedByName;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private Outcome outcome;

    @Column(name = "narrative", columnDefinition = "TEXT") private String  narrative;
    @Column(name = "report_ref", length = 500)              private String  reportRef;
    @Column(name = "next_due_on")                            private LocalDate nextDueOn;
}
