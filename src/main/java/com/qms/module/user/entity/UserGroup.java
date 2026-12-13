package com.qms.module.user.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Phase 4 Stage 8I — Cross-Functional Team / ad-hoc user group.
 *
 * A named bag of users used as a secondary routing target for QMS
 * workflows, notifications and training assignments. Independent of
 * the primary org tree (department / designation).
 */
@Entity
@Table(name = "qms_user_groups",
       uniqueConstraints = @UniqueConstraint(columnNames = "code"),
       indexes = {
           @Index(name = "idx_user_group_active", columnList = "is_active,is_deleted"),
           @Index(name = "idx_user_group_code",   columnList = "code")
       })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserGroup {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 64)
    private String code;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** Purpose tag — CFT / REVIEW_BOARD / TRAINING / APPROVAL / etc. */
    @Column(name = "purpose", length = 80)
    private String purpose;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private Boolean isDeleted = false;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @OneToMany(mappedBy = "group", cascade = CascadeType.ALL, orphanRemoval = true,
               fetch = FetchType.LAZY)
    @Builder.Default
    private List<UserGroupMember> members = new ArrayList<>();

    @PrePersist private void onCreate() { createdAt = LocalDateTime.now(); }
    @PreUpdate  private void onUpdate() { updatedAt = LocalDateTime.now(); }
}
