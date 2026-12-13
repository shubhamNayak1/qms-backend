package com.qms.module.dashboard.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * Per-role list of dashboard tiles hidden from users carrying that role.
 * Missing row = show all. See V39__dashboard_tile_visibility.sql.
 *
 * hidden_tiles is stored as a JSONB array in Postgres; we expose it as a
 * String here and serialize through the service to avoid pulling in a
 * hibernate-types dependency just for one column.
 */
@Entity
@Table(name = "dashboard_tile_visibility")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DashboardTileVisibility {

    @Id
    @Column(name = "role_name", length = 50, nullable = false)
    private String roleName;

    @Column(name = "hidden_tiles", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String hiddenTilesJson = "[]";

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;
}
