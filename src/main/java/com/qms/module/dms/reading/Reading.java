package com.qms.module.dms.reading;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One person who was asked to read one version. */
@Entity
@Table(name = "dms_readings")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Reading {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "document_id", nullable = false) private Long documentId;
    @Column(name = "doc_number", nullable = false, length = 40) private String docNumber;
    @Column(nullable = false, length = 10) private String version;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(name = "user_name", nullable = false) private String userName;
    @Column private String department;
    @Column(name = "asked_at", nullable = false) private LocalDateTime askedAt;
    @Column(name = "due_on", nullable = false) private LocalDate dueOn;
    @Column(name = "read_at") private LocalDateTime readAt;
    /** No longer needed: a newer version, or the person is not on the list any more. */
    @Column(name = "ended_at") private LocalDateTime endedAt;
    @Column(name = "end_reason") private String endReason;

    public boolean isOpen() { return readAt == null && endedAt == null; }
}
