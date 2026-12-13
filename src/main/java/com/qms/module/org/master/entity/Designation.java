package com.qms.module.org.master.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_designation",
       uniqueConstraints = @UniqueConstraint(columnNames = "code"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Designation extends BaseEntity {

    @Column(name = "code", nullable = false, length = 40)  private String code;
    @Column(name = "title", nullable = false, length = 160) private String title;

    /** Numeric rank — read by the positional workflow gate (higher = senior). */
    @Column(name = "rank_level") private Integer rankLevel;

    @Column(name = "description", columnDefinition = "TEXT") private String description;

    @Column(name = "is_active", nullable = false) @Builder.Default private boolean isActive = true;
    @Column(name = "is_deleted", nullable = false) @Builder.Default private boolean isDeleted = false;
}
