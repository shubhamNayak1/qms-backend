package com.qms.module.qms.changecontrol.taxonomy.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_cc_subtype")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CcSubtype {

    @Id
    @Column(name = "code", length = 60, nullable = false)
    private String code;

    @Column(name = "display_name", length = 160, nullable = false)
    private String displayName;

    @Column(name = "quality_system_code", length = 40, nullable = false)
    private String qualitySystemCode;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    @Column(name = "is_active", nullable = false)
    private Boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    private void prePersist() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
        if (active == null) active = Boolean.TRUE;
        if (sortOrder == null) sortOrder = 0;
    }

    @PreUpdate
    private void preUpdate() { updatedAt = LocalDateTime.now(); }
}
