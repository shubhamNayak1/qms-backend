package com.qms.module.qms.savedview.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "qms_saved_views")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QmsSavedView extends BaseEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /** capa / deviation / incident / changeControl / marketComplaint */
    @Column(name = "module_key", nullable = false, length = 30)
    private String moduleKey;

    /** PRIVATE / DEPT / GLOBAL — see V40. */
    @Column(name = "scope", nullable = false, length = 10)
    @Builder.Default
    private String scope = "PRIVATE";

    @Column(name = "dept_id")
    private Long deptId;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    /** Opaque JSON blob — frontend owns its schema. */
    @Column(name = "filters_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String filtersJson = "{}";

    @Column(name = "is_default", nullable = false)
    @Builder.Default
    private Boolean isDefault = false;
}
