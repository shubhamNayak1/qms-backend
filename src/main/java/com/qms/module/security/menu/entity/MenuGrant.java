package com.qms.module.security.menu.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * Phase 4 Stage 4 Block #4 — Menu gating.
 *
 * One row represents a visibility grant (or deny, when visible=false) for
 * a specific menu_key against a role, user or site. The effective
 * visibility for a user+menu_key is OR across every matching grant,
 * with an explicit {@code visible=false} row taking precedence over
 * any visible=true row at the same (user_id, menu_key) pair.
 */
@Entity
@Table(name = "qms_menu_grant",
       uniqueConstraints = @UniqueConstraint(columnNames = {"menu_key", "grant_type", "target_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MenuGrant extends BaseEntity {

    public enum GrantType { ROLE, USER, SITE }

    @Column(name = "menu_key", nullable = false, length = 80) private String menuKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "grant_type", nullable = false, length = 10)
    private GrantType grantType;

    @Column(name = "target_id", nullable = false) private Long targetId;

    @Column(name = "visible", nullable = false)
    @Builder.Default
    private boolean visible = true;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
