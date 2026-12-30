package com.qms.module.dms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A periodic review and its outcome. Never changed afterwards. */
@Entity
@Table(name = "dms_document_reviews")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DocumentReview {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "document_id", nullable = false, updatable = false)
    private Long documentId;

    /** The review date this review answered. */
    @Column(name = "due_date", updatable = false)
    private LocalDate dueDate;

    @Column(name = "next_review_date", nullable = false, updatable = false)
    private LocalDate nextReviewDate;

    public enum Outcome { NO_CHANGE, CHANGE, RETIRE }

    @Enumerated(EnumType.STRING) @Column(name = "outcome", nullable = false, updatable = false)
    @Builder.Default
    private Outcome outcome = Outcome.NO_CHANGE;

    @Column(name = "comments", nullable = false, length = 1000, updatable = false)
    private String comments;

    @Column(name = "reviewed_by_id", updatable = false)
    private Long reviewedById;

    @Column(name = "reviewed_by_name", nullable = false, length = 150, updatable = false)
    private String reviewedByName;

    @Column(name = "reviewed_at", nullable = false, updatable = false)
    private LocalDateTime reviewedAt;
}
