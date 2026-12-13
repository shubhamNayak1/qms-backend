package com.qms.module.qms.equipment.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(name = "qms_equipment")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Equipment extends BaseEntity {

    public enum Criticality { LOW, MEDIUM, HIGH, CRITICAL }
    public enum Status      { IN_SERVICE, PENDING_QUALIFICATION, UNDER_MAINTENANCE, RETIRED }

    @Column(name = "equipment_tag", nullable = false, unique = true, length = 80) private String equipmentTag;
    @Column(name = "name",          nullable = false, length = 200)                 private String name;
    @Column(name = "model",         length = 120)                                    private String model;
    @Column(name = "serial_no",     length = 120)                                    private String serialNo;
    @Column(name = "manufacturer",  length = 160)                                    private String manufacturer;
    @Column(name = "location",      length = 200)                                    private String location;
    @Column(name = "department_id")                                                   private Long   departmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "criticality", nullable = false, length = 10)
    @Builder.Default
    private Criticality criticality = Criticality.MEDIUM;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.IN_SERVICE;

    @Column(name = "installed_on")               private LocalDate installedOn;
    @Column(name = "next_calibration_on")        private LocalDate nextCalibrationOn;
    @Column(name = "next_pm_on")                 private LocalDate nextPmOn;
    @Column(name = "calibration_interval_months") private Integer  calibrationIntervalMonths;
    @Column(name = "pm_interval_months")          private Integer  pmIntervalMonths;

    @Column(name = "notes", columnDefinition = "TEXT") private String notes;
}
