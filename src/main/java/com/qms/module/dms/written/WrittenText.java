package com.qms.module.dms.written;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** The text of a document written in the application, as it was saved once. Rows are only added; the newest one counts. */
@Entity
@Table(name = "dms_written_texts")
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class WrittenText {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "document_id", nullable = false) private Long documentId;
    @Column(nullable = false) private Integer revision;
    /** JSON list of {@link Section}. */
    @Column(nullable = false, columnDefinition = "TEXT") private String sections;
    @Column(name = "saved_by_name", nullable = false, length = 150) private String savedByName;
    @Column(name = "saved_at", nullable = false) private LocalDateTime savedAt;
}
