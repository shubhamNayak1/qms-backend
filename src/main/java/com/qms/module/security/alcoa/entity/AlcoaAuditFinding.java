package com.qms.module.security.alcoa.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_alcoa_audit_finding")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AlcoaAuditFinding {

    public enum Principle {
        ATTRIBUTABLE, LEGIBLE, CONTEMPORANEOUS, ORIGINAL,
        ACCURATE, COMPLETE, CONSISTENT, ENDURING, AVAILABLE
    }

    public enum Severity { INFO, WARN, FAIL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false) private Long runId;

    @Enumerated(EnumType.STRING)
    @Column(name = "principle", nullable = false, length = 20)
    private Principle principle;

    @Column(name = "check_key", nullable = false, length = 80) private String checkKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 10)
    private Severity severity;

    @Column(name = "affected_count", nullable = false) @Builder.Default private Integer affectedCount = 0;

    @Column(name = "message",     nullable = false, columnDefinition = "TEXT") private String message;
    @Column(name = "sample_json", columnDefinition = "TEXT")                   private String sampleJson;

    @Column(name = "is_deleted", nullable = false) @Builder.Default private boolean isDeleted = false;
}
