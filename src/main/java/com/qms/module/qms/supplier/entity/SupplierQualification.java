package com.qms.module.qms.supplier.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "qms_supplier_qualification")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SupplierQualification extends BaseEntity {

    public enum Kind    { INITIAL, REQUALIFICATION, FOR_CAUSE }
    public enum Outcome { APPROVED, CONDITIONAL, REJECTED }

    @Column(name = "supplier_id", nullable = false) private Long supplierId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    @Builder.Default
    private Kind kind = Kind.INITIAL;

    @Column(name = "assessed_at", nullable = false)         private LocalDateTime assessedAt;
    @Column(name = "assessor_id")                            private Long          assessorId;
    @Column(name = "assessor_name", length = 150)            private String        assessorName;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private Outcome outcome;

    @Column(name = "audit_score")                            private Integer auditScore;
    @Column(name = "narrative", columnDefinition = "TEXT")   private String  narrative;
    @Column(name = "report_ref", length = 500)               private String  reportRef;
    @Column(name = "valid_until")                            private LocalDate validUntil;
}
