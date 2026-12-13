package com.qms.module.security.alcoa.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_alcoa_audit_run")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AlcoaAuditRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "started_at",   nullable = false) private LocalDateTime startedAt;
    @Column(name = "completed_at")                    private LocalDateTime completedAt;
    @Column(name = "triggered_by", length = 100)      private String triggeredBy;
    @Column(name = "duration_ms")                     private Integer durationMs;

    @Column(name = "checks_run",    nullable = false) @Builder.Default private Integer checksRun     = 0;
    @Column(name = "findings_info", nullable = false) @Builder.Default private Integer findingsInfo = 0;
    @Column(name = "findings_warn", nullable = false) @Builder.Default private Integer findingsWarn = 0;
    @Column(name = "findings_fail", nullable = false) @Builder.Default private Integer findingsFail = 0;

    @Column(name = "is_deleted", nullable = false) @Builder.Default private boolean isDeleted = false;
}
