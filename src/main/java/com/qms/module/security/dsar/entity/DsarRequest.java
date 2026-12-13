package com.qms.module.security.dsar.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_dsar_request")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DsarRequest extends BaseEntity {

    public enum RequestType { ACCESS, DELETE, RECTIFY }
    public enum Status      { PENDING, OPEN, IN_PROGRESS, COMPLETED, REJECTED }

    @Column(name = "subject_user_id") private Long   subjectUserId;
    @Column(name = "subject_name",  length = 160)  private String subjectName;
    @Column(name = "subject_email", length = 200)  private String subjectEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 10)
    private RequestType requestType;

    @Column(name = "request_notes", columnDefinition = "TEXT") private String requestNotes;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    @Builder.Default
    private Status status = Status.PENDING;

    @Column(name = "assigned_to_id") private Long   assignedToId;
    @Column(name = "decision_notes", columnDefinition = "TEXT") private String decisionNotes;
    @Column(name = "fulfilled_at")   private LocalDateTime fulfilledAt;
    @Column(name = "export_storage_key", length = 500) private String exportStorageKey;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
