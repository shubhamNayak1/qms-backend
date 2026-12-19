package com.qms.module.user.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8I — membership row for a {@link UserGroup}.
 *
 * {@code roleInGroup} is MEMBER by default; at most one LEAD per
 * group is a convention enforced at the service layer (the routing
 * engine picks the lead when a single owner is needed). The unique
 * constraint on (group_id, user_id) prevents dupes.
 */
@Entity
@Table(name = "qms_user_group_members",
       uniqueConstraints = @UniqueConstraint(
           name = "uq_group_member", columnNames = {"group_id", "user_id"}),
       indexes = {
           @Index(name = "idx_group_member_user",  columnList = "user_id"),
           @Index(name = "idx_group_member_group", columnList = "group_id")
       })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserGroupMember {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    private UserGroup group;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "role_in_group", nullable = false, length = 16)
    @Builder.Default
    private String roleInGroup = "MEMBER"; // or "LEAD"

    @Column(name = "added_at", nullable = false)
    private LocalDateTime addedAt;

    @Column(name = "added_by", length = 150)
    private String addedBy;

    /** Set when the person leaves the group (memberships are ended, never deleted). */
    @Column(name = "removed_at")
    private LocalDateTime removedAt;

    @Column(name = "removed_by", length = 150)
    private String removedBy;

    public boolean isCurrent() { return removedAt == null; }

    @PrePersist private void onCreate() {
        if (addedAt == null) addedAt = LocalDateTime.now();
    }
}
