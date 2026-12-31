package com.qms.module.dms.design;

import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.context.AuditContext;
import com.qms.common.exception.AppException;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsAction;
import com.qms.module.dms.copy.DmsSettings;
import com.qms.module.dms.copy.DmsSettingsRepository;
import com.qms.module.dms.service.DocumentFiles;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/** How the pages of documents look, set in one place and saved together. */
@Service
@RequiredArgsConstructor
public class PageLookService {

    /** The people who may change the PDF designs, see PdfTemplateController. */
    private static final Set<String> DESIGNERS = Set.of("ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_QA_MANAGER", "ROLE_QA_HEAD");

    private final DmsSettingsRepository settings;
    private final PdfTemplateService    templates;
    private final DocumentFiles         files;
    private final DmsAccess             permissions;

    @Transactional(readOnly = true)
    public PageLook.Screen screen() {
        requireAccess();
        return new PageLook.Screen(settings.current().look(), frame(), PageLook.Frame.of(templates.sharedDocumentDesign(), false), templates.sharedLogo(), designer());
    }

    /** What the pages look like with settings that aren't saved yet. */
    @Transactional(readOnly = true)
    public byte[] sample(PageLook.Change c) {
        requireAccess();
        return files.sample(c.look().style(), design(c.frame()));
    }

    @Audited(action = AuditAction.CONFIG_CHANGED, module = AuditModule.DOCUMENT, entityType = "DmsSettings", description = "Page design and stamps changed")
    @Transactional
    public PageLook.Screen save(PageLook.Change c) {
        requireAccess();
        if (c.frame() != null && !designer()) throw AppException.forbidden("Only QA Head, QA Manager or Super Admin can change the header and footer.");
        DmsSettings s = settings.current();
        String before = s.look() + "; header and footer " + frame();
        s.take(c.look());
        if (s.getWatermarkType() == DmsSettings.WatermarkType.TEXT && s.getWatermarkText() == null)
            throw AppException.badRequest("Enter the watermark text, or choose another watermark.");
        if (s.getWatermarkType() == DmsSettings.WatermarkType.LOGO && s.getCompanyLogo() == null)
            throw AppException.badRequest("Upload the company logo to use it as watermark.");
        files.sample(c.look().style(), design(c.frame()));   // refuses what can't be drawn
        s.touch();
        settings.save(s);
        if (c.frame() != null) templates.saveDocumentDesign(c.frame().own() ? c.frame().template() : null);
        AuditContextHolder.set(AuditContext.builder().entityId(1L)
                .description("Page design and stamps changed from " + before + " to " + s.look() + "; header and footer " + frame()).build());
        return screen();
    }

    /** The own header and footer, also while they are switched off: then they are there when somebody switches them on. */
    private PageLook.Frame frame() {
        return templates.ownDocumentDesign().map(t -> PageLook.Frame.of(t, Boolean.TRUE.equals(t.getEnabled())))
                .orElseGet(() -> PageLook.Frame.of(templates.sharedDocumentDesign(), false));
    }

    private PdfTemplate design(PageLook.Frame f) {
        return f == null ? templates.documentDesign() : f.own() ? f.template() : templates.sharedDocumentDesign();
    }

    private void requireAccess() { if (!designer()) permissions.require(DmsAction.SETTINGS); }

    private static boolean designer() {
        Authentication me = SecurityContextHolder.getContext().getAuthentication();
        return me != null && me.getAuthorities().stream().anyMatch(a -> DESIGNERS.contains(a.getAuthority()));
    }
}
