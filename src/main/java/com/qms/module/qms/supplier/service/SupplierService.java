package com.qms.module.qms.supplier.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.supplier.entity.Supplier;
import com.qms.module.qms.supplier.entity.SupplierQualification;
import com.qms.module.qms.supplier.repository.SupplierQualificationRepository;
import com.qms.module.qms.supplier.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 3 Block #6 — supplier registry + qualification.
 *
 * recordQualification() stamps the right side-effects on the parent:
 *   outcome = APPROVED     → supplier.status = APPROVED;
 *                             nextRequalDate bumped by requalIntervalMonths
 *   outcome = CONDITIONAL  → supplier.status = PENDING_QUALIFICATION;
 *                             nextRequalDate bumped by ½ the interval
 *   outcome = REJECTED     → supplier.status = DISQUALIFIED
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierService {

    private final SupplierRepository              supplierRepo;
    private final SupplierQualificationRepository qualRepo;
    private final OrgSecurityService              orgSecurity;

    // ── Supplier CRUD ──

    @Transactional(readOnly = true)
    public List<Supplier> list() {
        return supplierRepo.findAllByIsDeletedFalseOrderByLegalNameAsc();
    }

    @Transactional(readOnly = true)
    public Supplier get(Long id) {
        return supplierRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Supplier", id));
    }

    @Transactional
    public Supplier save(Supplier req) {
        Supplier row = req.getId() == null ? new Supplier()
                : get(req.getId());
        if (row.getId() == null) {
            if (req.getSupplierCode() == null || req.getLegalName() == null) {
                throw AppException.badRequest("supplierCode and legalName are required.");
            }
            if (supplierRepo.findBySupplierCodeAndIsDeletedFalse(req.getSupplierCode()).isPresent()) {
                throw AppException.badRequest("Supplier code already exists: " + req.getSupplierCode());
            }
            row.setSupplierCode(req.getSupplierCode());
        }
        row.setLegalName(req.getLegalName());
        row.setContactEmail(req.getContactEmail());
        row.setContactPhone(req.getContactPhone());
        row.setCountry(req.getCountry());
        row.setCategory(req.getCategory() == null ? Supplier.Category.RAW_MATERIAL : req.getCategory());
        row.setStatus(req.getStatus() == null ? Supplier.Status.DRAFT : req.getStatus());
        row.setCriticality(req.getCriticality() == null ? Supplier.Criticality.MEDIUM : req.getCriticality());
        row.setRequalIntervalMonths(req.getRequalIntervalMonths());
        row.setNextRequalDate(req.getNextRequalDate());
        row.setNotes(req.getNotes());
        return supplierRepo.save(row);
    }

    @Transactional
    public void delete(Long id) {
        Supplier s = get(id);
        s.setIsDeleted(true);
        supplierRepo.save(s);
    }

    // ── Qualifications ──

    @Transactional(readOnly = true)
    public List<SupplierQualification> qualifications(Long supplierId) {
        return qualRepo.findAllBySupplierIdAndIsDeletedFalseOrderByAssessedAtDesc(supplierId);
    }

    @Transactional
    public SupplierQualification recordQualification(Long supplierId, SupplierQualification req) {
        Supplier s = get(supplierId);
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        LocalDateTime now = ZoneIds.nowApp();

        SupplierQualification q = SupplierQualification.builder()
                .supplierId(supplierId)
                .kind(req.getKind() == null ? SupplierQualification.Kind.INITIAL : req.getKind())
                .assessedAt(req.getAssessedAt() == null ? now : req.getAssessedAt())
                .assessorId(me.getId())
                .assessorName(me.getFullName())
                .outcome(req.getOutcome())
                .auditScore(req.getAuditScore())
                .narrative(req.getNarrative())
                .reportRef(req.getReportRef())
                .validUntil(req.getValidUntil())
                .build();
        SupplierQualification saved = qualRepo.save(q);

        int months = s.getRequalIntervalMonths() == null ? 24 : s.getRequalIntervalMonths();
        switch (q.getOutcome()) {
            case APPROVED -> {
                s.setStatus(Supplier.Status.APPROVED);
                s.setNextRequalDate(now.toLocalDate().plusMonths(months));
            }
            case CONDITIONAL -> {
                s.setStatus(Supplier.Status.PENDING_QUALIFICATION);
                s.setNextRequalDate(now.toLocalDate().plusMonths(Math.max(1, months / 2)));
            }
            case REJECTED -> s.setStatus(Supplier.Status.DISQUALIFIED);
        }
        supplierRepo.save(s);
        return saved;
    }
}
