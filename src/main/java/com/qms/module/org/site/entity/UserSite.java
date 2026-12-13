package com.qms.module.org.site.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "user_sites",
       uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "site_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserSite extends BaseEntity {

    public enum Scope { READ, WRITE, APPROVE }

    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(name = "site_id", nullable = false) private Long siteId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, length = 20)
    @Builder.Default
    private Scope scope = Scope.READ;
}
