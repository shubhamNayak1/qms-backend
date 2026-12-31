package com.qms.module.notification.service;

import com.qms.common.product.Products;
import com.qms.common.exception.AppException;
import com.qms.module.notification.entity.EmailBranding;
import com.qms.module.notification.entity.EmailTemplate;
import com.qms.module.notification.repository.EmailBrandingRepository;
import com.qms.module.notification.repository.EmailTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Block #17 — stewardship of externalised email templates and tenant branding.
 *
 * Rendering happens here (subject + body interpolated through {@code render}).
 * Actual SMTP send stays out of scope for this block — a downstream EmailSender
 * wired to JavaMailSender can pick up the rendered output when that arrives.
 */
@Service
@RequiredArgsConstructor
public class EmailTemplateService {

    private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_]+)\\s*\\}\\}");
    private static final String DEFAULT_TENANT = "DEFAULT";

    private final EmailTemplateRepository templateRepo;
    private final EmailBrandingRepository brandingRepo;
    private final Products                products;

    // ── Templates CRUD ──

    @Transactional(readOnly = true)
    public List<EmailTemplate> list() {
        return templateRepo.findAllByIsDeletedFalseOrderByCodeAsc().stream().filter(t -> products.hasArea(t.getCode())).toList();
    }

    @Transactional(readOnly = true)
    public EmailTemplate byCode(String code) {
        return templateRepo.findByCodeAndIsDeletedFalse(code)
                .orElseThrow(() -> AppException.notFound("EmailTemplate " + code));
    }

    @Transactional
    public EmailTemplate upsert(EmailTemplate req) {
        EmailTemplate row = templateRepo.findByCodeAndIsDeletedFalse(req.getCode())
                .orElseGet(EmailTemplate::new);
        row.setCode(req.getCode());
        if (req.getDisplayName() != null) row.setDisplayName(req.getDisplayName());
        if (req.getSubject()     != null) row.setSubject(req.getSubject());
        if (req.getHtmlBody()    != null) row.setHtmlBody(req.getHtmlBody());
        row.setPlainBody(req.getPlainBody());
        row.setVariables(req.getVariables());
        row.setEnabled(req.isEnabled());
        return templateRepo.save(row);
    }

    // ── Branding ──

    @Transactional(readOnly = true)
    public EmailBranding getBranding() {
        return brandingRepo.findById(DEFAULT_TENANT).orElseGet(() -> EmailBranding.builder()
                .tenantKey(DEFAULT_TENANT)
                .fromName(products.appName())
                .headerColor("#1976d2")
                .updatedAt(LocalDateTime.now())
                .build());
    }

    @Transactional
    public EmailBranding saveBranding(EmailBranding req) {
        EmailBranding row = brandingRepo.findById(DEFAULT_TENANT)
                .orElseGet(() -> { EmailBranding e = new EmailBranding(); e.setTenantKey(DEFAULT_TENANT); return e; });
        row.setLogoUrl(req.getLogoUrl());
        row.setHeaderColor(req.getHeaderColor());
        row.setFromName(req.getFromName());
        row.setFromAddress(req.getFromAddress());
        row.setFooterHtml(req.getFooterHtml());
        row.setUpdatedAt(LocalDateTime.now());
        return brandingRepo.save(row);
    }

    // ── Rendering ──

    /** Rendered-pair result: subject + body with {{var}} replacements applied. */
    public record Rendered(String subject, String html, String plain) {}

    public Rendered render(String code, Map<String, Object> vars) {
        EmailTemplate t = byCode(code);
        if (!t.isEnabled()) throw AppException.badRequest("Email template " + code + " is disabled.");
        return new Rendered(
                interpolate(t.getSubject(),   vars),
                interpolate(t.getHtmlBody(),  vars),
                interpolate(t.getPlainBody(), vars));
    }

    private static String interpolate(String s, Map<String, Object> vars) {
        if (s == null || s.isEmpty() || vars == null || vars.isEmpty()) return s;
        Matcher m = VAR.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Object v = vars.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null ? "" : v.toString()));
        }
        m.appendTail(out);
        return out.toString();
    }
}
