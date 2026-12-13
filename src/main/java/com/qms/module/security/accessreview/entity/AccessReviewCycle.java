package com.qms.module.security.accessreview.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "qms_access_review_cycle",
       uniqueConstraints = @UniqueConstraint(columnNames = "code"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccessReviewCycle extends BaseEntity {

    public enum Status { DRAFT, OPEN, CLOSED }

    @Column(name = "code",  nullable = false, length = 40)  private String code;
    @Column(name = "title", nullable = false, length = 200) private String title;

    @Column(name = "description",    columnDefinition = "TEXT") private String description;
    @Column(name = "scope_site_ids", columnDefinition = "TEXT") private String scopeSiteIdsJson;
    @Column(name = "scope_role_ids", columnDefinition = "TEXT") private String scopeRoleIdsJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.DRAFT;

    @Column(name = "opened_at") private LocalDateTime openedAt;
    @Column(name = "closed_at") private LocalDateTime closedAt;
    @Column(name = "due_date")  private LocalDate     dueDate;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;
}
