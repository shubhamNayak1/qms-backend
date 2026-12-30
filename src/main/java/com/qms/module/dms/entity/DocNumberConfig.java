package com.qms.module.dms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8G (UR-11) — per-category doc-number prefix config.
 *
 * {@code DocumentService.generateDocNumber} resolves one row per
 * document type. When no row
 * exists the service falls back to the legacy
 * {@code DOC-<CAT3>-yyyyMM-NNNN} shape so existing installs keep
 * working without seed data.
 */
@Entity
@Table(name = "qms_dms_doc_number_config",
       uniqueConstraints = @UniqueConstraint(columnNames = "category"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DocNumberConfig {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Code of the document type. */
    @Column(name = "category", nullable = false, length = 40, unique = true)
    private String category;

    @Column(name = "prefix", nullable = false, length = 32)
    private String prefix;

    /** java.time.format DateTimeFormatter pattern — e.g. "yyyyMM" or "yyyy". */
    @Column(name = "date_pattern", nullable = false, length = 16)
    @Builder.Default
    private String datePattern = "yyyyMM";

    @Column(name = "sequence_width", nullable = false)
    @Builder.Default
    private Integer sequenceWidth = 4;

    @Column(name = "separator", nullable = false, length = 4)
    @Builder.Default
    private String separator = "-";

    /** Put the department's or the site's code into the number. */
    @Column(name = "with_department", nullable = false) @Builder.Default private Boolean withDepartment = false;
    @Column(name = "with_site",       nullable = false) @Builder.Default private Boolean withSite = false;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "updated_by", length = 150)
    private String updatedBy;

    @PrePersist private void onCreate() { createdAt = LocalDateTime.now(); }
    @PreUpdate  private void onUpdate() { updatedAt = LocalDateTime.now(); }
}
