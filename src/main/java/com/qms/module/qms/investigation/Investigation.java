package com.qms.module.qms.investigation;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.util.ZoneIds;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** The investigation of one quality record. Team, causes and whys are kept as JSON: they are always read and saved together. */
@Entity
@Table(name = "qms_investigation")
@Getter @Setter @NoArgsConstructor
public class Investigation {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "record_type", nullable = false, length = 30)
    private QmsRecordType recordType;

    @Column(name = "record_id", nullable = false)
    private Long recordId;

    @Column(name = "lead_id", nullable = false)
    private Long leadId;

    @Column(name = "lead_name", nullable = false, length = 150)
    private String leadName;

    @Column(name = "team", nullable = false, columnDefinition = "TEXT")
    private String team = "[]";

    @Column(name = "causes", nullable = false, columnDefinition = "TEXT")
    private String causes = "{}";

    @Column(name = "whys", nullable = false, columnDefinition = "TEXT")
    private String whys = "[]";

    @Column(name = "root_cause", columnDefinition = "TEXT")
    private String rootCause;

    @Column(name = "started_on", nullable = false)
    private LocalDate startedOn;

    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "completed_by", length = 150)
    private String completedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** Lead and team, to find their records. */
    @ElementCollection
    @CollectionTable(name = "qms_investigation_member", joinColumns = @JoinColumn(name = "investigation_id"))
    @Column(name = "user_id", nullable = false)
    private java.util.Set<Long> memberIds = new java.util.HashSet<>();

    @PrePersist void onCreate() { createdAt = updatedAt = ZoneIds.nowApp(); }
    @PreUpdate  void onUpdate() { updatedAt = ZoneIds.nowApp(); }
}
