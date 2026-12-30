package com.qms.module.dms.change;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A wish to create, change or retire a document, and what became of it. */
@Entity
@Table(name = "dms_change_requests")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeRequest {

    public enum Kind { NEW, CHANGE, RETIRE }
    /** OPEN waits for a decision, INFO for an answer of the requester, DEFERRED for its date; ACCEPTED is being worked on. */
    public enum Status { OPEN, INFO, DEFERRED, ACCEPTED, DECLINED, DONE, CANCELLED }
    public enum Category { CORRECTION, PROCESS, REGULATORY, REVIEW, ADMINISTRATIVE, OTHER }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, updatable = false) private String number;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private Kind kind;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    /** Empty for a new document until it is uploaded. */
    @Column(name = "doc_number") private String docNumber;
    @Column(nullable = false, updatable = false) private String title;
    @Column(nullable = false, updatable = false) private String reason;
    /** Empty for requests from before there were categories. */
    @Enumerated(EnumType.STRING) private Category category;
    @Column(nullable = false) @Builder.Default private Boolean urgent = false;
    @Column(name = "deferred_until") private LocalDate deferredUntil;
    @Column(name = "wanted_by", updatable = false) private LocalDate wantedBy;
    /** The version that carries out the change. */
    @Column(name = "document_id") private Long documentId;
    @Column(name = "requested_by_id", nullable = false, updatable = false) private Long requestedById;
    @Column(name = "requested_by_name", nullable = false, updatable = false) private String requestedByName;
    @Column(name = "requested_at", nullable = false, updatable = false) private LocalDateTime requestedAt;
    @Column(name = "decided_by_id") private Long decidedById;
    @Column(name = "decided_by_name") private String decidedByName;
    @Column(name = "decided_at") private LocalDateTime decidedAt;
    @Column(name = "decision_note") private String decisionNote;
    @Column(name = "closed_by_name") private String closedByName;
    @Column(name = "closed_at") private LocalDateTime closedAt;
    @Column(name = "closing_note") private String closingNote;

    public boolean undecided() { return status == Status.OPEN || status == Status.INFO || status == Status.DEFERRED; }
}
