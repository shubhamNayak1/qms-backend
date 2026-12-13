package com.qms.module.integration.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_integration_message")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class IntegrationMessage extends BaseEntity {

    public enum Direction { INBOUND, OUTBOUND }
    public enum Status    { PENDING, SENT, ACKED, FAILED, RETRYING, DEAD }

    @Column(name = "connector_id", nullable = false) private Long connectorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 10) private Direction direction;

    @Column(name = "topic", nullable = false, length = 80) private String topic;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.PENDING;

    @Column(name = "external_ref",  length = 200)                      private String  externalRef;
    @Column(name = "payload_json",  columnDefinition = "TEXT")          private String  payloadJson;
    @Column(name = "response_json", columnDefinition = "TEXT")          private String  responseJson;
    @Column(name = "http_status")                                       private Integer httpStatus;
    @Column(name = "attempts", nullable = false) @Builder.Default       private Integer attempts = 0;
    @Column(name = "next_attempt_at")                                   private LocalDateTime nextAttemptAt;
    @Column(name = "error_message", columnDefinition = "TEXT")          private String  errorMessage;
}
