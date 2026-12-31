package com.qms.module.user.delegation.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 4 Block #2 — Out-of-Office / Delegate.
 *
 * During {@code [startAt, endAt]} the grantor's approvals / tasks flow
 * through the delegate. The permission resolver, task router and
 * workflow engine consult the active delegation when evaluating a
 * grantor's pending work. Write operations go through
 * {@code UserDelegationService} so the lifecycle state machine is
 * enforced and audited.
 */
@Entity
@Table(name = "qms_user_delegation")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserDelegation extends BaseEntity {

    public enum Scope  { ALL, APPROVALS, TASKS }
    public enum Status { SCHEDULED, ACTIVE, EXPIRED, REVOKED }

    @Column(name = "grantor_id",  nullable = false) private Long grantorId;
    @Column(name = "delegate_id", nullable = false) private Long delegateId;

    @Column(name = "start_at", nullable = false) private LocalDateTime startAt;
    @Column(name = "end_at",   nullable = false) private LocalDateTime endAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 20)
    @Builder.Default
    private Scope scope = Scope.ALL;

    @Column(name = "reason", columnDefinition = "TEXT") private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.SCHEDULED;

    @Column(name = "revoked_at") private LocalDateTime revokedAt;
    @Column(name = "revoked_by") private Long revokedBy;

    @Column(name = "is_deleted", nullable = false) @Builder.Default private boolean isDeleted = false;

    /** Does this hand over approvals at this moment? By the clock, since a scheduler updates the status a little later. */
    public boolean coversApprovalsNow() {
        LocalDateTime now = LocalDateTime.now();
        return scope != Scope.TASKS && (status == Status.ACTIVE || status == Status.SCHEDULED)
                && !startAt.isAfter(now) && endAt.isAfter(now);
    }
}
