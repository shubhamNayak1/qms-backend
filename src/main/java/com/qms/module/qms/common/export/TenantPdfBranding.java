package com.qms.module.qms.common.export;

import com.qms.common.product.Products;
import com.qms.module.notification.repository.EmailBrandingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Block #20 — resolves the tenant branding (name, footer HTML) for PDF
 * reports. Reuses the email_branding row keyed on 'DEFAULT' so there is
 * one place to configure company identity across every outbound channel.
 * Falls back to the reports.export.company-name config when no branding
 * row exists yet.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TenantPdfBranding {

    private static final String DEFAULT_KEY = "DEFAULT";

    private final EmailBrandingRepository brandingRepo;
    private final Products products;

    @Value("${reports.export.company-name:QMS Organisation}")
    private String fallbackName;

    public String companyName() {
        try {
            return brandingRepo.findById(DEFAULT_KEY)
                    .map(b -> b.getFromName() != null && !b.getFromName().isBlank()
                            ? products.named(b.getFromName()) : fallbackName)
                    .orElse(fallbackName);
        } catch (Exception e) {
            // Resolution must not break the PDF — log and fall back silently.
            log.debug("TenantPdfBranding lookup failed, using fallback: {}", e.getMessage());
            return fallbackName;
        }
    }

    public String footerHtml() {
        try {
            return brandingRepo.findById(DEFAULT_KEY)
                    .map(b -> b.getFooterHtml())
                    .orElse(null);
        } catch (Exception e) {
            return null;
        }
    }
}
