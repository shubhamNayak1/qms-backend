package com.qms.module.dms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A document number set aside before the document exists. Once cancelled it is never given out again. */
@Entity
@Table(name = "dms_numbers")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DocumentNumber {

    public enum Status { RESERVED, USED, CANCELLED }

    @Id @Column(length = 40) private String number;
    @Column(nullable = false, updatable = false) private String category;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    @Column(nullable = false, updatable = false) private String purpose;
    @Column(name = "reserved_by_id", nullable = false, updatable = false) private Long reservedById;
    @Column(name = "reserved_by_name", nullable = false, updatable = false) private String reservedByName;
    @Column(name = "reserved_at", nullable = false, updatable = false) private LocalDateTime reservedAt;
    @Column(name = "closed_by_name") private String closedByName;
    @Column(name = "closed_at") private LocalDateTime closedAt;
    @Column(name = "cancel_reason") private String cancelReason;
}
