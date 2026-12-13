package com.qms.module.qms.deviation.service;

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
import com.qms.module.qms.capa.dto.response.CapaResponse;
import com.qms.module.qms.capa.service.CapaService;
import com.qms.module.qms.deviation.dto.request.DeviationRequest;
import com.qms.module.qms.deviation.dto.response.DeviationResponse;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.deviation.repository.DeviationRepository;
import com.qms.module.qms.deviation.repository.DeviationSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.AuditValueSerializer;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeviationService {

    private static final String TABLE = "qms_deviation";

    private final DeviationRepository    deviationRepository;
    private final CapaService            capaService;
    private final QmsWorkflowEngine      workflowEngine;
    private final EsignatureService      esignatureService;
    private final RecordNumberGenerator  recordNumberGenerator;
    private final QmsRecordMapper        recordMapper;
    private final AuditValueSerializer   auditSerializer;
    // Phase 4 Stage 7B — Deviation reuses the CC taxonomy.
    private final com.qms.module.qms.changecontrol.taxonomy.service.CcTaxonomyService ccTaxonomy;
    // Round-N (2026-07-04) tester CC-Point-2 · Issue 7.
    private final com.qms.module.org.service.OrgSecurityService orgSecurity;

    public PageResponse<DeviationResponse> search(QmsStatus status, Priority priority,
                                                   Long assignedTo, String department,
                                                   String deviationType, String search,
                                                   int page, int size) {

        Specification<Deviation> spec = DeviationSpecification.filter(status,priority,assignedTo,department,deviationType,search);
        spec = spec.and(com.qms.module.qms.common.repository.QmsVisibilitySpecification
                .visibleToCurrentUser(orgSecurity,
                        com.qms.common.enums.QmsRecordType.DEVIATION));
        var pageResult = deviationRepository.findAll(spec,
                PageRequest.of(page, size, Sort.by("createdAt").descending()));

        return PageResponse.of(pageResult.map(this::toResponse));
//        return PageResponse.of(
//                deviationRepository.search(status, priority, assignedTo, department, deviationType, search,
//                        PageRequest.of(page, size, Sort.by("createdAt").descending()))
//                        .map(this::toResponse));
    }

    public DeviationResponse getById(Long id) {
        return toResponse(findById(id));
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.DEVIATION, entityType = "Deviation", description = "Deviation record created")
    @Transactional
    public DeviationResponse create(DeviationRequest req) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "SYSTEM";

        Deviation d = Deviation.builder().build();
        d.setRecordNumber(recordNumberGenerator.generate(QmsRecordType.DEVIATION, TABLE));
        d.setStatus(QmsStatus.DRAFT);
        d.setRaisedByName(username);
        recordMapper.applyRequest(req, d);
        applyFields(req, d);

        Deviation saved = deviationRepository.save(d);
        log.info("Deviation created: {} by {}", saved.getRecordNumber(), username);
        return toResponse(saved);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse update(Long id, DeviationRequest req) {
        Deviation d = findById(id);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(d)))
                .build());
        if (d.isTerminal()) throw AppException.badRequest("Cannot update a " + d.getStatus() + " Deviation");
        recordMapper.applyRequest(req, d);
        applyFields(req, d);
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse transition(Long id, WorkflowRequest req) {
        Deviation d = findById(id);
        esignatureService.requireIfTerminal(
                req.getTargetStatus() == null ? null : req.getTargetStatus().name(),
                req.getSignaturePassword(), req.getSignatureMeaning(),
                com.qms.common.enums.QmsRecordType.DEVIATION.name(),
                d.getId(), d.getRecordNumber(), req.getComment());
        workflowEngine.transition(d, req.getTargetStatus(), req.getComment());
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse submit(Long id, String comment) {
        Deviation d = findById(id);
        workflowEngine.submit(d, comment);
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse approve(Long id, String comment) {
        Deviation d = findById(id);
        workflowEngine.approve(d, comment);
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.REJECT, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse reject(Long id, String comment) {
        Deviation d = findById(id);
        workflowEngine.reject(d, comment);
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.CLOSE, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse close(Long id, String comment) {
        Deviation d = findById(id);
        workflowEngine.close(d, comment);
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.CANCEL, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse cancel(Long id, String comment) {
        Deviation d = findById(id);
        workflowEngine.cancel(d, comment);
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.REOPEN, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse reopen(Long id, String comment) {
        Deviation d = findById(id);
        workflowEngine.reopen(d, comment);
        return toResponse(deviationRepository.save(d));
    }

    @Audited(action = AuditAction.DELETE, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0, captureNewValue = false, description = "Deviation record deleted")
    @Transactional
    public void delete(Long id) {
        Deviation d = findById(id);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(d)))
                .build());
        d.setIsDeleted(true);
        deviationRepository.save(d);
    }

    /**
     * Cross-module CAPA spawn — called from this Deviation's HOD Assessment
     * stage when {@code capa_required = true}. Idempotent: returns null if
     * the Deviation already carries a {@code linked_capa_number}.
     */
    @Audited(action = AuditAction.SUBMIT, module = AuditModule.DEVIATION,
             entityType = "Deviation", entityIdArgIndex = 0,
             description = "Deviation spawned a CAPA cross-link")
    @Transactional
    public CapaResponse spawnCapa(Long id, String preliminaryInvestigation) {
        Deviation d = findById(id);
        if (d.getLinkedCapaNumber() != null && !d.getLinkedCapaNumber().isBlank()) {
            log.info("Deviation {} already linked to CAPA {}; skipping spawn.",
                    d.getRecordNumber(), d.getLinkedCapaNumber());
            return null;
        }
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(d)))
                .build());

        CapaResponse capa = capaService.spawnFromParent(d, preliminaryInvestigation);
        d.setCapaRequired(true);
        d.setLinkedCapaNumber(capa.getRecordNumber());
        d.setCapaReference(capa.getRecordNumber());
        deviationRepository.save(d);
        log.info("Spawned CAPA {} from Deviation {}", capa.getRecordNumber(), d.getRecordNumber());
        return capa;
    }

    private Deviation findById(Long id) {
        return deviationRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Deviation", id));
    }

    /**
     * Enforces Searle's "observation not older than 24 hours" rule. A later
     * report must be filed as a separate root-cause investigation rather
     * than back-dated into a fresh Deviation. Also rejects future dates —
     * an observation cannot have happened after the record exists.
     */
    private void validateObservationDate(LocalDateTime observationDate) {
        LocalDateTime now = LocalDateTime.now();
        if (observationDate.isAfter(now)) {
            throw AppException.badRequest("Observation date cannot be in the future.");
        }
        if (Duration.between(observationDate, now).toHours() > 24) {
            throw AppException.badRequest(
                "Observation date is more than 24 hours old. Deviations older than 24 hours "
                + "must be filed as a separate root-cause investigation, not back-dated here.");
        }
    }

    private void applyFields(DeviationRequest req, Deviation d) {
        if (req.getParentIncidentId()        != null) d.setParentIncidentId(req.getParentIncidentId());
        if (req.getDeviationType()           != null) d.setDeviationType(req.getDeviationType());
        if (req.getShift()                   != null) d.setShift(req.getShift());
        if (req.getModeOfIntimation()        != null) d.setModeOfIntimation(req.getModeOfIntimation());
        if (req.getObservationDate()         != null) {
            validateObservationDate(req.getObservationDate());
            d.setObservationDate(req.getObservationDate());
        }
        if (req.getProductBatch()            != null) d.setProductBatch(req.getProductBatch());
        if (req.getProcessArea()             != null) d.setProcessArea(req.getProcessArea());
        if (req.getImpactAssessment()        != null) d.setImpactAssessment(HtmlSanitizer.sanitize(req.getImpactAssessment()));
        if (req.getCapaRequired()            != null) d.setCapaRequired(req.getCapaRequired());
        if (req.getCapaReference()           != null) d.setCapaReference(req.getCapaReference());
        if (req.getLinkedCapaNumber()        != null) d.setLinkedCapaNumber(req.getLinkedCapaNumber());
        if (req.getRegulatoryReportable()    != null) d.setRegulatoryReportable(req.getRegulatoryReportable());
        if (req.getSiteHeadRequired()        != null) d.setSiteHeadRequired(req.getSiteHeadRequired());
        if (req.getCustomerCommentRequired() != null) d.setCustomerCommentRequired(req.getCustomerCommentRequired());
        if (req.getInvestigationSummary()    != null) d.setInvestigationSummary(HtmlSanitizer.sanitize(req.getInvestigationSummary()));

        // Phase 4 Stage 7B — Impact taxonomy (shared with CC). Mirror
        // the CC applyFields rule: if the quality system changes and
        // no new subtype is supplied, clear the old subtype (it
        // belonged to the old quality system).
        if (req.getQualitySystemCode() != null || req.getImpactSubtypeCode() != null) {
            String nextQs = req.getQualitySystemCode() != null ? req.getQualitySystemCode() : d.getQualitySystemCode();
            String nextSt = req.getImpactSubtypeCode() != null ? req.getImpactSubtypeCode() : d.getImpactSubtypeCode();
            if (req.getQualitySystemCode() != null
                    && !req.getQualitySystemCode().equals(d.getQualitySystemCode())
                    && req.getImpactSubtypeCode() == null) {
                nextSt = null;
            }
            ccTaxonomy.validatePair(nextQs, nextSt);
            d.setQualitySystemCode(nextQs);
            d.setImpactSubtypeCode(nextSt);
        }
    }

    private DeviationResponse toResponse(Deviation d) {
        DeviationResponse r = new DeviationResponse();
        recordMapper.applyResponse(d, r);
        r.setParentIncidentId(d.getParentIncidentId());
        r.setDeviationType(d.getDeviationType());
        r.setShift(d.getShift());
        r.setModeOfIntimation(d.getModeOfIntimation());
        r.setObservationDate(d.getObservationDate());
        r.setProductBatch(d.getProductBatch());
        r.setProcessArea(d.getProcessArea());
        r.setImpactAssessment(d.getImpactAssessment());
        r.setCapaRequired(d.getCapaRequired());
        r.setCapaReference(d.getCapaReference());
        r.setLinkedCapaNumber(d.getLinkedCapaNumber());
        r.setRegulatoryReportable(d.getRegulatoryReportable());
        r.setSiteHeadRequired(d.getSiteHeadRequired());
        r.setCustomerCommentRequired(d.getCustomerCommentRequired());
        r.setInvestigationSummary(d.getInvestigationSummary());

        // Phase 4 Stage 7B — decorate taxonomy codes with display names.
        r.setQualitySystemCode(d.getQualitySystemCode());
        r.setImpactSubtypeCode(d.getImpactSubtypeCode());
        if (d.getQualitySystemCode() != null) {
            r.setQualitySystemName(ccTaxonomy.qsLabelMap().get(d.getQualitySystemCode()));
        }
        if (d.getImpactSubtypeCode() != null) {
            r.setImpactSubtypeName(ccTaxonomy.subtypeLabelMap().get(d.getImpactSubtypeCode()));
        }
        return r;
    }
}
