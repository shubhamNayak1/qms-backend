package com.qms.module.qms.recall.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_recall")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Recall extends BaseEntity {

    public enum RecallClass { I, II, III }
    public enum Scope       { DOMESTIC, INTERNATIONAL, GLOBAL }
    public enum Status      { DRAFT, INITIATED, IN_PROGRESS, COMPLETED, TERMINATED }

    @Column(name = "recall_number", nullable = false, unique = true, length = 30)
    private String recallNumber;

    @Column(name = "product_name", nullable = false, length = 200) private String productName;

    @Enumerated(EnumType.STRING)
    @Column(name = "recall_class", nullable = false, length = 10)
    @Builder.Default
    private RecallClass recallClass = RecallClass.II;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT") private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 20)
    @Builder.Default
    private Scope scope = Scope.DOMESTIC;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.DRAFT;

    @Column(name = "initiated_at")                  private LocalDateTime initiatedAt;
    @Column(name = "completed_at")                  private LocalDateTime completedAt;
    @Column(name = "initiated_by_id")               private Long   initiatedById;
    @Column(name = "initiated_by_name", length=150) private String initiatedByName;

    @Column(name = "closing_note", columnDefinition = "TEXT") private String closingNote;
    @Column(name = "source_record_type", length = 30) private String sourceRecordType;
    @Column(name = "source_record_id")                private Long   sourceRecordId;
}
