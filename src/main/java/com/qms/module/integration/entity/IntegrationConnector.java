package com.qms.module.integration.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_integration_connector")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class IntegrationConnector extends BaseEntity {

    public enum Kind       { SAP, ORACLE_ERP, LIMS, MES, GENERIC_REST, GENERIC_SOAP }
    public enum Direction  { INBOUND, OUTBOUND, BOTH }
    public enum AuthScheme { NONE, BASIC, BEARER, OAUTH2_CC, MTLS, HMAC }

    @Column(name = "code", nullable = false, unique = true, length = 40) private String code;
    @Column(name = "name", nullable = false, length = 160)                private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20) private Kind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 10)
    @Builder.Default
    private Direction direction = Direction.BOTH;

    @Column(name = "base_url", length = 500) private String baseUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "auth_scheme", nullable = false, length = 20)
    @Builder.Default
    private AuthScheme authScheme = AuthScheme.NONE;

    @Column(name = "auth_secret_ref", length = 200)            private String authSecretRef;
    @Column(name = "config_json",     columnDefinition = "TEXT") private String configJson;

    @Column(name = "enabled",     nullable = false) @Builder.Default private boolean enabled = false;
    @Column(name = "last_ok_at")                                       private LocalDateTime lastOkAt;
    @Column(name = "last_fail_at")                                     private LocalDateTime lastFailAt;
    @Column(name = "last_error",  columnDefinition = "TEXT")          private String        lastError;
}
