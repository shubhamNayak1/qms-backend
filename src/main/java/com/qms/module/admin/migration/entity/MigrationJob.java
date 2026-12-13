package com.qms.module.admin.migration.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_migration_job")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MigrationJob extends BaseEntity {

    public enum TargetKind { CAPA, DEVIATION, INCIDENT, CHANGE_CONTROL, MARKET_COMPLAINT, OOS, SUPPLIER, EQUIPMENT }
    public enum Status     { DRAFT, VALIDATED, RUNNING, COMPLETED, PARTIAL, FAILED }

    @Column(name = "job_number",   nullable = false, unique = true, length = 30) private String jobNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_kind", nullable = false, length = 30)
    private TargetKind targetKind;

    @Column(name = "source_label", length = 200)                    private String sourceLabel;
    @Column(name = "mapping_json", columnDefinition = "TEXT")       private String mappingJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.DRAFT;

    @Column(name = "total_rows",   nullable = false) @Builder.Default private Integer totalRows   = 0;
    @Column(name = "success_rows", nullable = false) @Builder.Default private Integer successRows = 0;
    @Column(name = "failed_rows",  nullable = false) @Builder.Default private Integer failedRows  = 0;

    @Column(name = "uploaded_at")                       private LocalDateTime uploadedAt;
    @Column(name = "completed_at")                      private LocalDateTime completedAt;
    @Column(name = "uploaded_by_id")                    private Long          uploadedById;
    @Column(name = "uploaded_by_name", length = 150)    private String        uploadedByName;

    @Column(name = "last_error", columnDefinition = "TEXT") private String lastError;
}
