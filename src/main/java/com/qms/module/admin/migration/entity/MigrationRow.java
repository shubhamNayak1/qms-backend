package com.qms.module.admin.migration.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_migration_row",
       uniqueConstraints = @UniqueConstraint(columnNames = {"job_id", "row_index"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MigrationRow extends BaseEntity {

    public enum Outcome { PENDING, SUCCESS, FAILED, SKIPPED }

    @Column(name = "job_id",    nullable = false) private Long   jobId;
    @Column(name = "row_index", nullable = false) private Integer rowIndex;

    @Column(name = "source_json", columnDefinition = "TEXT") private String sourceJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    @Builder.Default
    private Outcome outcome = Outcome.PENDING;

    @Column(name = "target_record_id")                       private Long   targetRecordId;
    @Column(name = "target_record_number", length = 50)       private String targetRecordNumber;
    @Column(name = "error_message",        columnDefinition = "TEXT") private String errorMessage;
}
