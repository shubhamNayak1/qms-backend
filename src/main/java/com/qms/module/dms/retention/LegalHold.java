package com.qms.module.dms.retention;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A document needed for an inspection, a complaint or a court: all its versions stay where they are. */
@Entity
@Table(name = "dms_holds")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class LegalHold {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "doc_number", nullable = false, length = 40) private String docNumber;
    @Column(nullable = false, length = 1000) private String reason;
    @Column(name = "placed_by_name", nullable = false) private String placedByName;
    @Column(name = "placed_at", nullable = false) private LocalDateTime placedAt;
    @Column(name = "lifted_by_name") private String liftedByName;
    @Column(name = "lifted_at") private LocalDateTime liftedAt;
    @Column(name = "lift_reason") private String liftReason;
}
