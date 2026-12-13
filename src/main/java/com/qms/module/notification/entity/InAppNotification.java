package com.qms.module.notification.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_inapp_notification")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class InAppNotification extends BaseEntity {

    public enum Severity { INFO, WARN, CRITICAL }

    @Column(name = "recipient_user_id", nullable = false) private Long   recipientUserId;
    @Column(name = "event_code",        nullable = false, length = 80) private String eventCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 10)
    @Builder.Default
    private Severity severity = Severity.INFO;

    @Column(name = "record_type",   length = 40) private String recordType;
    @Column(name = "record_id")                  private Long   recordId;
    @Column(name = "record_number", length = 30) private String recordNumber;

    @Column(name = "title", nullable = false, length = 255)    private String title;
    @Column(name = "body",  columnDefinition = "TEXT")         private String body;
    @Column(name = "url",   length = 500)                      private String url;

    @Column(name = "read_at") private LocalDateTime readAt;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
