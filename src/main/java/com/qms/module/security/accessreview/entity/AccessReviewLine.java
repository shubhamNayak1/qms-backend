package com.qms.module.security.accessreview.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_access_review_line",
       uniqueConstraints = @UniqueConstraint(columnNames = {"cycle_id", "user_id", "role_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccessReviewLine extends BaseEntity {

    public enum Verdict { PENDING, APPROVED, REVOKE, MODIFY }

    @Column(name = "cycle_id", nullable = false) private Long cycleId;
    @Column(name = "user_id",  nullable = false) private Long userId;
    @Column(name = "role_id",  nullable = false) private Long roleId;

    @Column(name = "reviewer_id") private Long reviewerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "verdict", nullable = false, length = 15)
    @Builder.Default
    private Verdict verdict = Verdict.PENDING;

    @Column(name = "comment",     columnDefinition = "TEXT") private String comment;
    @Column(name = "reviewed_at") private LocalDateTime reviewedAt;

    // Filled in for the screen
    @Transient private String cycleCode;
    @Transient private String userName;
    @Transient private String roleName;
    /** Whether the person has the role today. */
    @Transient private Boolean roleHeld;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
