package com.qms.module.dms.copy;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Someone needs a controlled copy and asks the people who issue them. */
@Entity
@Table(name = "dms_copy_requests")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CopyRequest {

    public enum Status { OPEN, ISSUED, DECLINED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "document_id", nullable = false, updatable = false) private Long documentId;
    @Column(name = "quantity",    nullable = false, updatable = false) private Integer quantity;
    @Column(name = "department",  updatable = false) private String department;
    @Column(name = "location",    updatable = false) private String location;
    @Column(name = "reason",      nullable = false, updatable = false) private String reason;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false) private Status status;
    @Column(name = "requested_by_id",   nullable = false, updatable = false) private Long requestedById;
    @Column(name = "requested_by_name", nullable = false, updatable = false) private String requestedByName;
    @Column(name = "requested_at",      nullable = false, updatable = false) private LocalDateTime requestedAt;
    @Column(name = "decided_by_name") private String decidedByName;
    @Column(name = "decided_at")      private LocalDateTime decidedAt;
    @Column(name = "decision_note")   private String decisionNote;
}
