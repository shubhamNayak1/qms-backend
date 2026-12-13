package com.qms.module.qms.supplier.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(name = "qms_supplier")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Supplier extends BaseEntity {

    public enum Category    { RAW_MATERIAL, PACKAGING, SERVICES, EQUIPMENT, CONTRACT_MFG }
    public enum Status      { DRAFT, PENDING_QUALIFICATION, APPROVED, SUSPENDED, DISQUALIFIED }
    public enum Criticality { LOW, MEDIUM, HIGH, CRITICAL }

    @Column(name = "supplier_code", nullable = false, unique = true, length = 40) private String supplierCode;
    @Column(name = "legal_name",    nullable = false, length = 255)                 private String legalName;
    @Column(name = "contact_email", length = 160)                                   private String contactEmail;
    @Column(name = "contact_phone", length = 40)                                    private String contactPhone;
    @Column(name = "country",       length = 80)                                    private String country;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    @Builder.Default
    private Category category = Category.RAW_MATERIAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "criticality", nullable = false, length = 10)
    @Builder.Default
    private Criticality criticality = Criticality.MEDIUM;

    @Column(name = "next_requal_date")           private LocalDate nextRequalDate;
    @Column(name = "requal_interval_months")     private Integer  requalIntervalMonths;

    @Column(name = "notes", columnDefinition = "TEXT") private String notes;
}
