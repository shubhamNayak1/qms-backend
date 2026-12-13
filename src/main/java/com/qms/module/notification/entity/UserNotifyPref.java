package com.qms.module.notification.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_user_notify_pref",
       uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "event_code"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserNotifyPref extends BaseEntity {

    @Column(name = "user_id",    nullable = false)                private Long   userId;
    @Column(name = "event_code", nullable = false, length = 80)   private String eventCode;

    @Column(name = "enabled", nullable = false)
    @Builder.Default
    private boolean enabled = true;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
