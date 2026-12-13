package com.qms.module.reports.custom.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * Phase 4 Stage 11 — a user's saved custom report over bi_qms_records.
 *
 * The {@link #definition} column holds the {@link com.qms.module.reports.custom.dto.SavedReportSpec}
 * serialized as JSONB. Every save / run / delete passes through
 * CustomReportService, which audits the action and compiles the spec
 * against the strict allow-list before any SQL is built.
 *
 * Owner-scoped by default; flip {@link #shared} TRUE to let any user
 * with MOD_REPORTS see (but not edit) it.
 */
@Entity
@Table(name = "qms_saved_report")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CustomReport extends BaseEntity {

    @Column(name = "name", nullable = false, length = 160) private String name;

    @Column(name = "description", columnDefinition = "TEXT") private String description;

    @Column(name = "owner_id", nullable = false) private Long ownerId;

    @Column(name = "shared", nullable = false)
    @Builder.Default
    private Boolean shared = Boolean.FALSE;

    // Stored as TEXT (see V108). Compiler parses the full blob in Java.
    @Column(name = "definition", nullable = false, columnDefinition = "TEXT")
    private String definition;
}
