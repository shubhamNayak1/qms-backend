package com.qms.module.admin.fieldhelp.service;

import com.qms.common.product.Products;
import com.qms.common.exception.AppException;
import com.qms.module.admin.fieldhelp.entity.FieldHelp;
import com.qms.module.admin.fieldhelp.repository.FieldHelpRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Phase 4 Stage 9F — Admin-editable field help text.
 *
 * Upsert by (module, field_key): a new fieldKey creates a row; an
 * existing one updates in place. Admin tab calls save() per edit.
 * Public read (map-shaped) is cached in-memory by the caller via
 * tiny tanstack-style in-tree cache, so a page load is one GET
 * per module.
 */
@Service
@RequiredArgsConstructor
public class FieldHelpService {

    private final FieldHelpRepository repo;
    private final Products             products;

    @Transactional(readOnly = true)
    public List<FieldHelp> listAll() {
        return repo.findAllByIsDeletedFalseOrderByModuleAscSortOrderAscFieldKeyAsc().stream()
                .filter(h -> products.hasArea(h.getModule())).toList();
    }

    /** Public, map-shaped read for the UI: { field_key -> help_text }. */
    @Transactional(readOnly = true)
    public Map<String, String> helpFor(String module) {
        if (!products.hasArea(module)) return Map.of();
        return repo.findAllByModuleAndIsDeletedFalseAndEnabledTrueOrderBySortOrderAsc(module)
                .stream()
                .collect(Collectors.toMap(FieldHelp::getFieldKey, FieldHelp::getHelpText,
                        (a, b) -> a, java.util.LinkedHashMap::new));
    }

    @Transactional
    public FieldHelp save(FieldHelp req) {
        if (req.getModule() == null || req.getModule().isBlank())
            throw AppException.badRequest("module is required");
        if (req.getFieldKey() == null || req.getFieldKey().isBlank())
            throw AppException.badRequest("fieldKey is required");
        if (req.getHelpText() == null || req.getHelpText().isBlank())
            throw AppException.badRequest("helpText is required");
        products.requireArea(req.getModule());

        FieldHelp row = repo.findByModuleAndFieldKeyAndIsDeletedFalse(
                req.getModule(), req.getFieldKey()).orElseGet(FieldHelp::new);
        row.setModule(req.getModule());
        row.setFieldKey(req.getFieldKey());
        row.setLabel(req.getLabel());
        row.setHelpText(req.getHelpText());
        row.setSortOrder(req.getSortOrder() == null ? 0 : req.getSortOrder());
        row.setEnabled(req.getEnabled() == null ? Boolean.TRUE : req.getEnabled());
        return repo.save(row);
    }
}
