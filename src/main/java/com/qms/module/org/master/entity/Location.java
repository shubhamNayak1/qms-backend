package com.qms.module.org.master.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_location",
       uniqueConstraints = @UniqueConstraint(columnNames = "code"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Location extends BaseEntity {

    /** Owning site — nullable for global locations (training rooms, HQ). */
    @Column(name = "site_id") private Long siteId;

    @Column(name = "code",    nullable = false, length = 40)  private String code;
    @Column(name = "name",    nullable = false, length = 160) private String name;

    @Column(name = "building", length = 80) private String building;
    @Column(name = "floor",    length = 40) private String floor;
    @Column(name = "room",     length = 80) private String room;

    @Column(name = "is_active", nullable = false) @Builder.Default private boolean isActive = true;
    @Column(name = "is_deleted", nullable = false) @Builder.Default private boolean isDeleted = false;
}
