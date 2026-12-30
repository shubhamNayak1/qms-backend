package com.qms.module.dms.relation;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A document depends on another one that changed; its owner checks whether it must change, too. */
@Entity
@Table(name = "dms_relation_checks")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RelationCheck {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "relation_id", nullable = false, updatable = false) private Long relationId;
    /** The document to check. */
    @Column(name = "doc_number", nullable = false, updatable = false) private String docNumber;
    /** The one that changed. */
    @Column(name = "other_number", nullable = false, updatable = false) private String otherNumber;
    /** "version 2.0 is effective" */
    @Column(nullable = false) private String what;
    @Column(nullable = false) private LocalDateTime since;
    @Column(name = "change_needed") private Boolean changeNeeded;
    private String note;
    @Column(name = "checked_by_name") private String checkedByName;
    @Column(name = "checked_at") private LocalDateTime checkedAt;
}
