package com.qms.module.notification.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Block #17 — single-row (per tenant) branding carried into every email.
 * Keyed on tenantKey; 'DEFAULT' until multi-tenant partitioning lands.
 */
@Entity
@Table(name = "email_branding")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EmailBranding {

    @Id
    @Column(name = "tenant_key", length = 40)
    private String tenantKey;

    @Column(name = "logo_url", length = 500)
    private String logoUrl;

    @Column(name = "header_color", length = 30)
    private String headerColor;

    @Column(name = "from_name", length = 160)
    private String fromName;

    @Column(name = "from_address", length = 160)
    private String fromAddress;

    @Column(name = "footer_html", columnDefinition = "TEXT")
    private String footerHtml;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
