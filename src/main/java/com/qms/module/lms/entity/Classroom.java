package com.qms.module.lms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8D (TM-6 / TM-21 / TM-23 / TM-24) — classroom (training room).
 *
 * A reusable physical space with a fixed capacity and optional
 * equipment list. {@link TrainingSession} books one via
 * {@code classroom_id}; when booked, attendance is capped at this
 * capacity, which closes the 1:1 gating gap (TM-23 / TM-24).
 */
@Entity
@Table(name = "lms_classrooms",
       indexes = {
           @Index(name = "idx_classroom_active", columnList = "is_active"),
           @Index(name = "idx_classroom_code",   columnList = "code")
       })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Classroom {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 64)
    private String code;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "location", length = 300)
    private String location;

    /** Seating capacity. TM-21 — attendance is refused above this. */
    @Column(name = "capacity", nullable = false)
    private Integer capacity;

    /** Free-text equipment list; e.g. "Projector, Whiteboard, Wi-Fi". */
    @Column(name = "equipment", columnDefinition = "TEXT")
    private String equipment;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @PrePersist private void onCreate() { createdAt = LocalDateTime.now(); }
    @PreUpdate  private void onUpdate() { updatedAt = LocalDateTime.now(); }
}
