package com.qms.module.dms.reading;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** People who must read every version of a document. */
@Entity
@Table(name = "dms_reading_rules")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReadingRule {

    public enum Kind { PERSON, GROUP, DEPARTMENT }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "doc_number", nullable = false, length = 40) private String docNumber;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private Kind kind;
    /** The person or group; a department goes by its name. */
    @Column(name = "target_id") private Long targetId;
    @Column(name = "target_name", nullable = false, length = 200) private String targetName;
    /** Days to read it, from the day a person is asked. */
    @Column(nullable = false) private Integer days;
    @Column(name = "added_by_name", nullable = false) private String addedByName;
    @Column(name = "added_at", nullable = false) private LocalDateTime addedAt;
    @Column(name = "ended_by_name") private String endedByName;
    @Column(name = "ended_at") private LocalDateTime endedAt;
    @Column(name = "end_reason") private String endReason;
}
