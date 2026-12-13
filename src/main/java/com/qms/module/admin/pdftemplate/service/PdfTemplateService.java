package com.qms.module.admin.pdftemplate.service;

import com.qms.common.exception.AppException;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.admin.pdftemplate.repository.PdfTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Phase 4 Stage 9G — Admin-editable PDF templates.
 *
 * Upsert by module. {@link #resolve(String)} returns the row for a
 * module, falling back to the COMMON row (then a built-in safe
 * default) so the PDF writers never NPE regardless of admin state.
 */
@Service
@RequiredArgsConstructor
public class PdfTemplateService {

    private static final PdfTemplate SAFE_DEFAULT = PdfTemplate.builder()
            .module("COMMON")
            .coverTitle("Baseras QMS report")
            .coverSubtitle("Confidential — internal use only")
            .headerLine("Baseras QMS")
            .footerLine("Generated via Baseras QMS. 21 CFR Part 11 compliant. Do not distribute.")
            .includeCover(false)
            .enabled(true)
            .build();

    private final PdfTemplateRepository repo;

    @Transactional(readOnly = true)
    public List<PdfTemplate> listAll() {
        return repo.findAllByIsDeletedFalseOrderByModuleAsc();
    }

    /** Public resolver used by every PDF writer. Never returns null. */
    @Transactional(readOnly = true)
    public PdfTemplate resolve(String module) {
        String m = module == null ? "COMMON" : module.toUpperCase();
        Optional<PdfTemplate> specific = repo.findByModuleAndIsDeletedFalse(m)
                .filter(t -> Boolean.TRUE.equals(t.getEnabled()));
        if (specific.isPresent()) return specific.get();
        return repo.findByModuleAndIsDeletedFalse("COMMON")
                .filter(t -> Boolean.TRUE.equals(t.getEnabled()))
                .orElse(SAFE_DEFAULT);
    }

    @Transactional
    public PdfTemplate save(PdfTemplate req) {
        if (req.getModule() == null || req.getModule().isBlank())
            throw AppException.badRequest("module is required");
        String key = req.getModule().trim().toUpperCase();
        PdfTemplate row = repo.findByModuleAndIsDeletedFalse(key).orElseGet(PdfTemplate::new);
        row.setModule(key);
        row.setCoverTitle(req.getCoverTitle());
        row.setCoverSubtitle(req.getCoverSubtitle());
        row.setHeaderLine(req.getHeaderLine());
        row.setFooterLine(req.getFooterLine());
        row.setIncludeCover(Boolean.TRUE.equals(req.getIncludeCover()));
        row.setEnabled(req.getEnabled() == null ? Boolean.TRUE : req.getEnabled());
        return repo.save(row);
    }

    @Transactional
    public void softDelete(Long id) {
        PdfTemplate row = repo.findById(id).orElseThrow(() -> AppException.notFound("PdfTemplate", id));
        row.setIsDeleted(true);
        repo.save(row);
    }
}
