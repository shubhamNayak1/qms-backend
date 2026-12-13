package com.qms.module.org.site.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

// Phase 3 #12 multi-site entity. Explicit JPA name — the original
// com.qms.module.org.entity.Site (mapped to "sites" table) would
// otherwise share the default entity name "Site" and Hibernate
// refuses to register two entities with the same name.
@Entity(name = "MultiSite")
@Table(name = "qms_site")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Site extends BaseEntity {

    @Column(name = "site_code", nullable = false, unique = true, length = 20) private String siteCode;
    @Column(name = "name",      nullable = false, length = 160)                private String name;
    @Column(name = "address",   length = 400)                                   private String address;
    @Column(name = "country",   length = 80)                                    private String country;
    @Column(name = "timezone",  length = 80)                                    private String timezone;

    @Column(name = "is_default", nullable = false) @Builder.Default
    private boolean isDefault = false;
}
