package com.qms.module.admin.erp.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_erp_connector",
       uniqueConstraints = @UniqueConstraint(columnNames = {"code"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ErpConnector extends BaseEntity {

    public enum Kind { SAP, ORACLE, OTHER }
    public enum AuthMethod { NONE, BEARER, BASIC, API_KEY, OAUTH2_CC }

    @Column(name = "code", nullable = false, length = 40)  private String code;
    @Column(name = "name", nullable = false, length = 120) private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)  private Kind   kind;

    @Column(name = "base_url", nullable = false, length = 400) private String baseUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "auth_method", nullable = false, length = 30) @Builder.Default
    private AuthMethod authMethod = AuthMethod.BEARER;

    /**
     * Reference to a credential (env var / Render secret ref).
     * The actual secret VALUE is never read into the DB.
     */
    @Column(name = "credential_ref", length = 80) private String credentialRef;
    @Column(name = "tenant",         length = 80) private String tenant;

    @Column(name = "options_json", columnDefinition = "TEXT") private String optionsJson;

    @Column(name = "enabled", nullable = false) @Builder.Default
    private Boolean enabled = Boolean.FALSE;

    @Column(name = "last_ping_at")                             private LocalDateTime lastPingAt;
    @Column(name = "last_ping_ok")                             private Boolean       lastPingOk;
    @Column(name = "last_ping_message", length = 400)          private String        lastPingMessage;
}
