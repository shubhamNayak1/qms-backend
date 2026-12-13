package com.qms.module.mobile.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_mobile_device",
       uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "device_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MobileDevice extends BaseEntity {

    public enum Platform { IOS, ANDROID, WEB }

    @Column(name = "user_id",   nullable = false)                private Long   userId;
    @Column(name = "device_id", nullable = false, length = 120)  private String deviceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false, length = 20)
    private Platform platform;

    @Column(name = "push_token",  nullable = false, columnDefinition = "TEXT") private String pushToken;
    @Column(name = "app_version", length = 30)                                  private String appVersion;
    @Column(name = "os_version",  length = 30)                                  private String osVersion;
    @Column(name = "locale",      length = 20)                                  private String locale;
    @Column(name = "last_seen_at")                                              private LocalDateTime lastSeenAt;
}
