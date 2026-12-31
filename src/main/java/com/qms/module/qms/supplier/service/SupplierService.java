package com.qms.module.qms.supplier.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.qms.register.RegisterAccess;
import static com.qms.module.qms.register.RegisterAccess.required;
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

import java.time.LocalDate;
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
    private final RegisterAccess                  registers;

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

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Supplier", description = "Supplier saved")
    @Transactional
    public Supplier save(Supplier req) {
        Supplier row = req.getId() == null ? new Supplier()
                : get(req.getId());
        if (row.getId() == null) {
            required(req.getSupplierCode(), "Supplier code");
            if (supplierRepo.findBySupplierCodeAndIsDeletedFalse(req.getSupplierCode()).isPresent()) {
                throw AppException.badRequest("Supplier code already exists: " + req.getSupplierCode());
            }
            row.setSupplierCode(req.getSupplierCode());
        }
        else registers.before(row);
        required(req.getLegalName(), "Name");
        Supplier.Status wanted = req.getStatus() == null ? row.getId() == null ? Supplier.Status.DRAFT : row.getStatus() : req.getStatus();
        if (wanted == Supplier.Status.APPROVED && (row.getId() == null || row.getStatus() != Supplier.Status.APPROVED))
            throw AppException.badRequest("A supplier is approved by a qualification.");
        row.setLegalName(req.getLegalName());
        row.setContactEmail(req.getContactEmail());
        row.setContactPhone(req.getContactPhone());
        row.setCountry(req.getCountry());
        row.setCategory(req.getCategory() == null ? Supplier.Category.RAW_MATERIAL : req.getCategory());
        row.setStatus(wanted);
        row.setCriticality(req.getCriticality() == null ? Supplier.Criticality.MEDIUM : req.getCriticality());
        row.setRequalIntervalMonths(req.getRequalIntervalMonths());
        row.setNextRequalDate(req.getNextRequalDate());
        row.setNotes(req.getNotes());
        return supplierRepo.save(row);
    }

    // ── Qualifications ──

    @Transactional(readOnly = true)
    public List<SupplierQualification> qualifications(Long supplierId) {
        return qualRepo.findAllBySupplierIdAndIsDeletedFalseOrderByAssessedAtDesc(supplierId);
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.QMS, entityType = "Supplier", description = "Supplier qualification recorded", entityIdArgIndex = 0)
    @Transactional
    public SupplierQualification recordQualification(Long supplierId, SupplierQualification req) {
        Supplier s = get(supplierId);
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        required(req.getOutcome(), "Outcome");
        required(req.getNarrative(), "Findings");
        if (req.getAuditScore() != null && (req.getAuditScore() < 0 || req.getAuditScore() > 100)) throw AppException.badRequest("The score is between 0 and 100.");
        LocalDateTime now = ZoneIds.nowApp();
        if (req.getAssessedAt() != null && req.getAssessedAt().isAfter(now)) throw AppException.badRequest("The assessment can't be in the future.");
        registers.before(s);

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
                s.setNextRequalDate(next(q, months));
            }
            case CONDITIONAL -> {
                s.setStatus(Supplier.Status.PENDING_QUALIFICATION);
                s.setNextRequalDate(next(q, Math.max(1, months / 2)));
            }
            case REJECTED -> s.setStatus(Supplier.Status.DISQUALIFIED);
        }
        supplierRepo.save(s);
        return saved;
    }

    private static LocalDate next(SupplierQualification q, int months) {
        return q.getValidUntil() != null ? q.getValidUntil() : q.getAssessedAt().toLocalDate().plusMonths(months);
    }
}
