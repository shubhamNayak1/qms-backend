package com.qms.module.dms.relation;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A document that belongs to another. It holds for all their versions. */
@Entity
@Table(name = "dms_relations")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DocumentRelation {

    public enum Kind { PARENT, FORM, REFERENCE, TEMPORARY }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "doc_number", nullable = false, updatable = false) private String docNumber;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false) private Kind kind;
    @Column(name = "other_number", nullable = false, updatable = false) private String otherNumber;
    @Column(name = "added_by_name", nullable = false, updatable = false) private String addedByName;
    @Column(name = "added_at", nullable = false, updatable = false) private LocalDateTime addedAt;
    @Column(name = "ended_by_name") private String endedByName;
    @Column(name = "ended_at") private LocalDateTime endedAt;
    @Column(name = "end_reason") private String endReason;
}
