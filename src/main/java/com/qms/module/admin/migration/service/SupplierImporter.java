package com.qms.module.admin.migration.service;

import com.qms.module.admin.migration.entity.MigrationJob;
import com.qms.module.qms.supplier.entity.Supplier;
import com.qms.module.qms.supplier.service.SupplierService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class SupplierImporter implements TargetImporter {

    private final SupplierService supplierService;

    @Override public boolean handles(MigrationJob.TargetKind kind) {
        return kind == MigrationJob.TargetKind.SUPPLIER;
    }

    @Override public ImportResult importOne(MigrationJob job, Map<String, String> src) {
        Supplier req = Supplier.builder()
                .supplierCode(src.getOrDefault("supplier_code", src.get("code")))
                .legalName(src.get("legal_name"))
                .contactEmail(src.get("contact_email"))
                .contactPhone(src.get("contact_phone"))
                .country(src.get("country"))
                .category(parseCategory(src.get("category")))
                .criticality(parseCriticality(src.get("criticality")))
                .notes(src.get("notes"))
                .build();
        Supplier saved = supplierService.save(req);
        return new ImportResult(saved.getId(), saved.getSupplierCode());
    }

    private static Supplier.Category parseCategory(String s) {
        if (s == null || s.isBlank()) return Supplier.Category.RAW_MATERIAL;
        try { return Supplier.Category.valueOf(s.trim().toUpperCase()); }
        catch (Exception e) { return Supplier.Category.RAW_MATERIAL; }
    }
    private static Supplier.Criticality parseCriticality(String s) {
        if (s == null || s.isBlank()) return Supplier.Criticality.MEDIUM;
        try { return Supplier.Criticality.valueOf(s.trim().toUpperCase()); }
        catch (Exception e) { return Supplier.Criticality.MEDIUM; }
    }
}
