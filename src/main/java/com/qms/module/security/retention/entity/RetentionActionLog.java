package com.qms.module.security.retention.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_retention_action_log")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RetentionActionLog {

    /** PURGE stays only so log rows written before purge was removed still load. */
    public enum Action { ARCHIVE, PURGE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "record_type",   nullable = false, length = 40) private String recordType;
    @Column(name = "record_id",     nullable = false)              private Long   recordId;
    @Column(name = "record_number", length = 30)                   private String recordNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 10)
    private Action action;

    @Column(name = "policy_id") private Long policyId;

    @Column(name = "executed_at", nullable = false)
    @Builder.Default
    private LocalDateTime executedAt = LocalDateTime.now();
}
