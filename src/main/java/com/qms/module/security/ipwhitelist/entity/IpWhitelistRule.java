package com.qms.module.security.ipwhitelist.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_ip_whitelist")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class IpWhitelistRule extends BaseEntity {

    public enum Scope { GLOBAL, ROLE, USER }
    public enum Mode  { ALLOW, DENY }

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 10)
    private Scope scope;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 10)
    @Builder.Default
    private Mode mode = Mode.ALLOW;

    @Column(name = "role_name", length = 80) private String roleName;
    @Column(name = "user_id")                 private Long   userId;

    @Column(name = "cidr",  nullable = false, length = 45) private String  cidr;
    @Column(name = "label", length = 160)                   private String label;

    @Column(name = "enabled", nullable = false) @Builder.Default private boolean enabled = true;
}
