package com.qms.module.qms.complaint.service;

import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.util.HtmlSanitizer;
import com.qms.common.response.PageResponse;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.capa.repository.CapaSpecification;
import com.qms.module.qms.common.dto.request.WorkflowRequest;
import com.qms.module.qms.common.service.QmsRecordMapper;
import com.qms.module.qms.common.service.RecordNumberGenerator;
import com.qms.module.qms.common.service.EsignatureService;
import com.qms.module.qms.common.workflow.QmsWorkflowEngine;
import com.qms.module.qms.complaint.dto.request.MarketComplaintRequest;
import com.qms.module.qms.complaint.dto.response.MarketComplaintResponse;
import com.qms.module.qms.complaint.entity.MarketComplaint;
import com.qms.module.qms.complaint.repository.MarketComplaintRepository;
import com.qms.module.qms.complaint.repository.MarketComplaintSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.AuditValueSerializer;

import java.time.LocalDate;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MarketComplaintService {

    private static final String TABLE = "qms_market_complaint";

    private final MarketComplaintRepository complaintRepository;
    private final com.qms.module.qms.capa.service.CapaService capaService;
    private final QmsWorkflowEngine         workflowEngine;
    private final EsignatureService         esignatureService;
    private final com.qms.module.qms.common.service.QmsRecordGuard recordGuard;
    private final RecordNumberGenerator     recordNumberGenerator;
    private final QmsRecordMapper           recordMapper;
    private final AuditValueSerializer      auditSerializer;
    // Round-N (2026-07-04) tester CC-Point-2 · Issue 7.
    private final com.qms.module.qms.common.access.QmsAccess access;

    public PageResponse<MarketComplaintResponse> search(QmsStatus status, Priority priority,
                                                         String category, Long assignedTo,
                                                         Boolean reportableOnly, String search,
                                                         int page, int size) {

        Specification<MarketComplaint> spec = MarketComplaintSpecification.filter(status,priority,category,assignedTo,reportableOnly,search);
        spec = spec.and(com.qms.module.qms.common.repository.QmsVisibilitySpecification
                .visibleToCurrentUser(access,
                        com.qms.common.enums.QmsRecordType.MARKET_COMPLAINT));
        var pageResult = complaintRepository.findAll(spec,
                PageRequest.of(page, size, Sort.by("createdAt").descending()));

        return PageResponse.of(pageResult.map(this::toResponse));
//        return PageResponse.of(
//                complaintRepository.search(status, priority, category, assignedTo,
//                        reportableOnly, search,
//                        PageRequest.of(page, size, Sort.by("createdAt").descending()))
//                        .map(this::toResponse));
    }

    public MarketComplaintResponse getById(Long id) {
        MarketComplaintResponse r = toResponse(findById(id));
        if (r.getParentComplaintId() != null)
            complaintRepository.findById(r.getParentComplaintId()).ifPresent(p -> r.setParentComplaintNumber(p.getRecordNumber()));
        return r;
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", description = "MarketComplaint record created")
    @Transactional
    public MarketComplaintResponse create(MarketComplaintRequest req) {
        recordGuard.requireNotSystemAccount();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "SYSTEM";

        MarketComplaint mc = MarketComplaint.builder().build();
        mc.setRecordNumber(recordNumberGenerator.generate(QmsRecordType.MARKET_COMPLAINT, TABLE));
        mc.setStatus(QmsStatus.DRAFT);
        mc.setRaisedByName(username);
        recordGuard.stampRaiser(mc);
        if (req.getReceivedDate() == null) mc.setReceivedDate(LocalDate.now());
        recordMapper.applyRequest(req, mc);
        applyFields(req, mc);

        MarketComplaint saved = complaintRepository.save(mc);

        recordGuard.logCreate(QmsRecordType.MARKET_COMPLAINT, saved, toResponse(saved));
        log.info("Market Complaint created: {} by {}", saved.getRecordNumber(), username);
        return toResponse(saved);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse update(Long id, MarketComplaintRequest req) {
        MarketComplaint mc = findById(id);
        workflowEngine.requireCanEdit(mc);
        java.util.Map<String, Object> auditBefore = recordGuard.snapshot(toResponse(mc));
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(mc)))
                .build());
        if (mc.isTerminal()) throw AppException.badRequest("Cannot update a " + mc.getStatus() + " Market Complaint");
        recordMapper.applyRequest(req, mc);
        applyFields(req, mc);
        MarketComplaintResponse auditAfter = toResponse(complaintRepository.save(mc));
        recordGuard.logUpdate(QmsRecordType.MARKET_COMPLAINT, mc, auditBefore, auditAfter);
        return auditAfter;
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse transition(Long id, WorkflowRequest req) {
        MarketComplaint mc = findById(id);
        esignatureService.requireForTransition(
                req.getTargetStatus() == null ? null : req.getTargetStatus().name(),
                req.getSignaturePassword(), req.getSignatureMeaning(),
                com.qms.common.enums.QmsRecordType.MARKET_COMPLAINT.name(),
                mc.getId(), mc.getRecordNumber(), req.getComment());
        workflowEngine.transition(mc, req.getTargetStatus(), req.getComment());
        return toResponse(complaintRepository.save(mc));
    }

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse submit(Long id, String comment) {
        MarketComplaint mc = findById(id);
        requireRaiserFields(mc);
        workflowEngine.submit(mc, comment);
        return toResponse(complaintRepository.save(mc));
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse approve(Long id, String comment) {
        MarketComplaint mc = findById(id);
        workflowEngine.approve(mc, comment);
        return toResponse(complaintRepository.save(mc));
    }

    @Audited(action = AuditAction.REJECT, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse reject(Long id, String comment) {
        MarketComplaint mc = findById(id);
        workflowEngine.reject(mc, comment);
        return toResponse(complaintRepository.save(mc));
    }

    @Audited(action = AuditAction.CLOSE, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse close(Long id, String comment) {
        MarketComplaint mc = findById(id);
        workflowEngine.close(mc, comment);
        return toResponse(complaintRepository.save(mc));
    }

    @Audited(action = AuditAction.CANCEL, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse cancel(Long id, String comment) {
        MarketComplaint mc = findById(id);
        workflowEngine.cancel(mc, comment);
        return toResponse(complaintRepository.save(mc));
    }

    @Audited(action = AuditAction.REOPEN, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0)
    @Transactional
    public MarketComplaintResponse reopen(Long id, String comment, String signaturePassword) {
        MarketComplaint mc = findById(id);
        // Phase 4 Stage 8F — Part-11 e-sign gate on reopen.
        esignatureService.require(signaturePassword, "REOPEN",
                QmsRecordType.MARKET_COMPLAINT.name(), mc.getId(), mc.getRecordNumber(),
                "REOPEN", null, comment);
        workflowEngine.reopen(mc, comment);
        return toResponse(complaintRepository.save(mc));
    }

    @Audited(action = AuditAction.DELETE, module = AuditModule.MARKET_COMPLAINT, entityType = "MarketComplaint", entityIdArgIndex = 0, captureNewValue = false, description = "MarketComplaint record deleted")
    @Transactional
    public void delete(Long id) {
        MarketComplaint mc = findById(id);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(mc)))
                .build());
        mc.setIsDeleted(true);
        complaintRepository.save(mc);
    }

    /**
     * Cross-module CAPA spawn — called when this Market Complaint needs a
     * CAPA cross-link. Stamps the new CAPA's record number on this MC's
     * {@code capa_reference}. Idempotent.
     */
    @Audited(action = AuditAction.SUBMIT, module = AuditModule.MARKET_COMPLAINT,
             entityType = "MarketComplaint", entityIdArgIndex = 0,
             description = "Market Complaint spawned a CAPA cross-link")
    @Transactional
    public com.qms.module.qms.capa.dto.response.CapaResponse spawnCapa(
            Long id, String preliminaryInvestigation) {
        MarketComplaint mc = findById(id);
        access.requireOn(mc, com.qms.module.qms.common.access.QmsAction.RAISE_CAPA);
        if (mc.getCapaReference() != null && !mc.getCapaReference().isBlank()) {
            log.info("Market Complaint {} already linked to CAPA {}; skipping spawn.",
                    mc.getRecordNumber(), mc.getCapaReference());
            return null;
        }
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(mc)))
                .build());

        var capa = capaService.spawnFromParent(mc, preliminaryInvestigation);
        mc.setCapaRequired(true);
        mc.setCapaReference(capa.getRecordNumber());
        complaintRepository.save(mc);
        log.info("Spawned CAPA {} from Market Complaint {}",
                capa.getRecordNumber(), mc.getRecordNumber());
        return capa;
    }

    private MarketComplaint findById(Long id) {
        return complaintRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Market Complaint", id));
    }

    /** The fields marked with a star on the form; a draft or an imported row may still lack them. */
    private static void requireRaiserFields(MarketComplaint mc) {
        if (mc.getDepartmentId() == null && (mc.getDepartment() == null || mc.getDepartment().isBlank()))
            throw AppException.badRequest("Department is required.");
        if (mc.getCustomerName() == null || mc.getCustomerName().isBlank())
            throw AppException.badRequest("Customer / Vendor / Client Name is required.");
    }

    private void applyFields(MarketComplaintRequest req, MarketComplaint mc) {
        if (req.getReceivedDate() != null && req.getReceivedDate().isAfter(LocalDate.now()))
            throw AppException.badRequest("Received Date cannot be in the future.");
        if (req.getComplaintOrigin()           != null) mc.setComplaintOrigin(req.getComplaintOrigin());
        if (req.getParentComplaintId()         != null) mc.setParentComplaintId(req.getParentComplaintId());
        if (req.getComplaintSubject()          != null) mc.setComplaintSubject(req.getComplaintSubject());
        if (req.getCustomerName()              != null) mc.setCustomerName(req.getCustomerName());
        if (req.getCustomerContact()           != null) mc.setCustomerContact(req.getCustomerContact());
        if (req.getCustomerCountry()           != null) mc.setCustomerCountry(req.getCustomerCountry());
        if (req.getProductName()               != null) mc.setProductName(req.getProductName());
        if (req.getBatchNumber()               != null) mc.setBatchNumber(req.getBatchNumber());
        if (req.getExpiryDate()                != null) mc.setExpiryDate(req.getExpiryDate());
        if (req.getComplaintCategory()         != null) mc.setComplaintCategory(req.getComplaintCategory());
        if (req.getComplaintSource()           != null) mc.setComplaintSource(req.getComplaintSource());
        if (req.getReceivedDate()              != null) mc.setReceivedDate(req.getReceivedDate());
        if (req.getReportableToAuthority()     != null) mc.setReportableToAuthority(req.getReportableToAuthority());
        if (req.getAuthorityReportReference()  != null) mc.setAuthorityReportReference(req.getAuthorityReportReference());
        if (req.getAuthorityReportDate()       != null) mc.setAuthorityReportDate(req.getAuthorityReportDate());
        if (req.getResolutionDetails()         != null) mc.setResolutionDetails(HtmlSanitizer.sanitize(req.getResolutionDetails()));
        if (req.getCustomerResponse()          != null) mc.setCustomerResponse(HtmlSanitizer.sanitize(req.getCustomerResponse()));
        if (req.getCustomerNotifiedDate()      != null) mc.setCustomerNotifiedDate(req.getCustomerNotifiedDate());
        if (req.getCustomerSatisfied()         != null) mc.setCustomerSatisfied(req.getCustomerSatisfied());
        if (req.getCapaReference()             != null) mc.setCapaReference(req.getCapaReference());
        if (req.getCapaRequired()              != null) mc.setCapaRequired(req.getCapaRequired());
        if (req.getSampleReturned()            != null) mc.setSampleReturned(req.getSampleReturned());
        if (req.getInvestigationFindings()     != null) mc.setInvestigationFindings(HtmlSanitizer.sanitize(req.getInvestigationFindings()));
        if (req.getImpactAssessment()          != null) mc.setImpactAssessment(HtmlSanitizer.sanitize(req.getImpactAssessment()));
    }

    private MarketComplaintResponse toResponse(MarketComplaint mc) {
        MarketComplaintResponse r = new MarketComplaintResponse();
        recordMapper.applyResponse(mc, r);
        r.setComplaintOrigin(mc.getComplaintOrigin());
        r.setParentComplaintId(mc.getParentComplaintId());
        r.setComplaintSubject(mc.getComplaintSubject());
        r.setCustomerName(mc.getCustomerName());
        r.setCustomerContact(mc.getCustomerContact());
        r.setCustomerCountry(mc.getCustomerCountry());
        r.setProductName(mc.getProductName());
        r.setBatchNumber(mc.getBatchNumber());
        r.setExpiryDate(mc.getExpiryDate());
        r.setComplaintCategory(mc.getComplaintCategory());
        r.setComplaintSource(mc.getComplaintSource());
        r.setReceivedDate(mc.getReceivedDate());
        r.setReportableToAuthority(mc.getReportableToAuthority());
        r.setAuthorityReportReference(mc.getAuthorityReportReference());
        r.setAuthorityReportDate(mc.getAuthorityReportDate());
        r.setResolutionDetails(mc.getResolutionDetails());
        r.setCustomerResponse(mc.getCustomerResponse());
        r.setCustomerNotifiedDate(mc.getCustomerNotifiedDate());
        r.setCustomerSatisfied(mc.getCustomerSatisfied());
        r.setCapaReference(mc.getCapaReference());
        r.setCapaRequired(mc.getCapaRequired());
        r.setSampleReturned(mc.getSampleReturned());
        r.setInvestigationFindings(mc.getInvestigationFindings());
        r.setImpactAssessment(mc.getImpactAssessment());
        return r;
    }
}
