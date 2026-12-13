package com.qms.module.audit.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_record_change_log")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecordChangeLog extends BaseEntity {

    public enum ChangeKind { CREATE, UPDATE, DELETE, STATUS, COMMENT, ATTACHMENT }

    @Column(name = "record_type",   nullable = false, length = 30)  private String recordType;
    @Column(name = "record_id",     nullable = false)               private Long   recordId;
    @Column(name = "record_number", length = 80)                     private String recordNumber;

    @Column(name = "field_key",   nullable = false, length = 120)   private String fieldKey;
    @Column(name = "field_label", length = 200)                     private String fieldLabel;

    @Enumerated(EnumType.STRING)
    @Column(name = "change_kind", nullable = false, length = 20)
    @Builder.Default
    private ChangeKind changeKind = ChangeKind.UPDATE;

    @Column(name = "old_value", columnDefinition = "TEXT") private String oldValue;
    @Column(name = "new_value", columnDefinition = "TEXT") private String newValue;

    @Column(name = "changed_at",      nullable = false)   private LocalDateTime changedAt;
    @Column(name = "changed_by_id")                       private Long          changedById;
    @Column(name = "changed_by_name", length = 150)       private String        changedByName;

    @Column(name = "reason", length = 400)                 private String reason;
    @Column(name = "electronic_sig_id")                    private Long   electronicSigId;
}
