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
    private final com.qms.module.qms.incident.repository.IncidentRepository incidentRepository;
    private final CapaService            capaService;
    private final QmsWorkflowEngine      workflowEngine;
    private final EsignatureService      esignatureService;
    private final com.qms.module.qms.common.service.QmsRecordGuard recordGuard;
    private final RecordNumberGenerator  recordNumberGenerator;
    private final QmsRecordMapper        recordMapper;
    private final AuditValueSerializer   auditSerializer;
    // Phase 4 Stage 7B — Deviation reuses the CC taxonomy.
    private final com.qms.module.qms.changecontrol.taxonomy.service.CcTaxonomyService ccTaxonomy;
    // Round-N (2026-07-04) tester CC-Point-2 · Issue 7.
    private final com.qms.module.org.service.OrgSecurityService orgSecurity;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final com.qms.module.qms.duty.RecordDuties duties;
    private final com.qms.module.qms.common.service.CarriedFiles carriedFiles;

    public PageResponse<DeviationResponse> search(QmsStatus status, Priority priority,
                                                   Long assignedTo, String department,
                                                   String deviationType, String search,
                                                   int page, int size) {

        Specification<Deviation> spec = DeviationSpecification.filter(status,priority,assignedTo,department,deviationType,search);
        spec = spec.and(com.qms.module.qms.common.repository.QmsVisibilitySpecification
                .visibleToCurrentUser(access,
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
        DeviationResponse r = toResponse(findById(id));
        if (r.getParentIncidentId() != null)
            incidentRepository.findById(r.getParentIncidentId()).ifPresent(i -> r.setParentIncidentNumber(i.getRecordNumber() + " — " + i.getTitle()));
        return r;
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.DEVIATION, entityType = "Deviation", description = "Deviation record created")
    @Transactional
    public DeviationResponse create(DeviationRequest req) {
        recordGuard.requireNotSystemAccount();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "SYSTEM";

        Deviation d = Deviation.builder().build();
        d.setRecordNumber(recordNumberGenerator.generate(QmsRecordType.DEVIATION, TABLE));
        d.setStatus(QmsStatus.DRAFT);
        d.setRaisedByName(username);
        recordGuard.stampRaiser(d);
        recordMapper.applyRequest(req, d);
        applyFields(req, d);

        Deviation saved = deviationRepository.saveAndFlush(d);
        takeIncidentFiles(saved);

        recordGuard.logCreate(QmsRecordType.DEVIATION, saved, toResponse(saved));
        log.info("Deviation created: {} by {}", saved.getRecordNumber(), username);
        return toResponse(saved);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse update(Long id, DeviationRequest req) {
        Deviation d = findById(id);
        workflowEngine.requireCanEdit(d);
        java.util.Map<String, Object> auditBefore = recordGuard.snapshot(toResponse(d));
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(d)))
                .build());
        if (d.isTerminal()) throw AppException.badRequest("Cannot update a " + d.getStatus() + " Deviation");
        Long incidentBefore = d.getParentIncidentId();
        recordMapper.applyRequest(req, d);
        applyFields(req, d);
        if (!java.util.Objects.equals(incidentBefore, d.getParentIncidentId())) takeIncidentFiles(d);
        DeviationResponse auditAfter = toResponse(deviationRepository.save(d));
        recordGuard.logUpdate(QmsRecordType.DEVIATION, d, auditBefore, auditAfter);
        return auditAfter;
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DEVIATION, entityType = "Deviation", entityIdArgIndex = 0)
    @Transactional
    public DeviationResponse transition(Long id, WorkflowRequest req) {
        Deviation d = findById(id);
        esignatureService.requireForTransition(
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
        takeIncidentFiles(d);   // the incident may have got more files since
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
        // Phase 4 Stage 7D — Critical deviation QRM gate.
        // Regulator convention: a Critical deviation cannot be closed
        // without a documented Quality Risk Management review. The
        // Initiator / HOD records the QRM reference + outcome; we block
        // closure here when either field is missing. Non-Critical
        // deviations are unaffected. Category comparison is case-insensitive
        // so legacy "Critical" / "critical" rows both match.
        if (d.getCategory() != null
                && "critical".equalsIgnoreCase(d.getCategory().trim())) {
            if (isBlank(d.getQrmReference()) || isBlank(d.getQrmOutcome())) {
                throw AppException.badRequest(
                    "Critical deviations require a documented QRM before closure — "
                  + "both QRM Reference and QRM Outcome must be filled.");
            }
            if (d.getQrmCompletedAt() == null) {
                d.setQrmCompletedAt(LocalDateTime.now());
            }
        }
        workflowEngine.close(d, comment);
        return toResponse(deviationRepository.save(d));
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }

    /**
     * Phase 4 Stage 7D — repeat-record candidate finder.
     *
     * UI reads this when the Initiator / HOD is about to flag the
     * Deviation as a repeat; returns prior Deviations matching on
     * either product batch or process area so they can pick the
     * actual parent. Current record is excluded.
     */
    public java.util.List<DeviationResponse> repeatCandidates(Long id) {
        Deviation d = findById(id);
        return deviationRepository
                .findRepeatCandidates(d.getId(), d.getProductBatch(), d.getProcessArea())
                .stream().map(this::toResponse).toList();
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
    public DeviationResponse reopen(Long id, String comment, String signaturePassword) {
        Deviation d = findById(id);
        // Phase 4 Stage 8F — Part-11 e-sign gate on reopen.
        esignatureService.require(signaturePassword, "REOPEN",
                QmsRecordType.DEVIATION.name(), d.getId(), d.getRecordNumber(),
                "REOPEN", null, comment);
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
     * Cross-module CAPA spawn — called from this Deviation's screen.
     * Refused when the record already has one.
     */
    @Audited(action = AuditAction.SUBMIT, module = AuditModule.DEVIATION,
             entityType = "Deviation", entityIdArgIndex = 0,
             description = "CAPA raised from this record")
    @Transactional
    public CapaResponse spawnCapa(Long id, String reason) {
        Deviation d = findById(id);
        access.requireMayRaiseCapa(d);
        duties.requireNoCapa(d);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(d)))
                .build());

        CapaResponse capa = capaService.spawnFromParent(d, reason);
        d.takeCapaRequired(true);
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

    private void takeIncidentFiles(Deviation d) {
        if (d.getParentIncidentId() != null) incidentRepository.findById(d.getParentIncidentId()).filter(access::canView).ifPresent(i -> carriedFiles.take(i, d));
    }

    private void applyFields(DeviationRequest req, Deviation d) {
        if (req.getParentIncidentId()        != null) d.setParentIncidentId(req.getParentIncidentId());
        if (req.getDeviationType()           != null) d.setDeviationType(req.getDeviationType());
        if (req.getShift()                   != null) d.setShift(req.getShift());
        if (req.getModeOfIntimation()        != null) d.setModeOfIntimation(req.getModeOfIntimation());
        // Saving a draft again later must not fail on a date that was fine when it was entered.
        if (req.getObservationDate() != null
                && !req.getObservationDate().withSecond(0).withNano(0).equals(d.getObservationDate() == null ? null
                        : d.getObservationDate().withSecond(0).withNano(0))) {
            validateObservationDate(req.getObservationDate());
            d.setObservationDate(req.getObservationDate());
        }
        if (req.getProductBatch()            != null) d.setProductBatch(req.getProductBatch());
        if (req.getProcessArea()             != null) d.setProcessArea(req.getProcessArea());
        if (req.getImpactAssessment()        != null) d.setImpactAssessment(HtmlSanitizer.sanitize(req.getImpactAssessment()));
        d.takeCapaRequired(req.getCapaRequired());
        if (req.getCapaReference()           != null) d.setCapaReference(req.getCapaReference());
        if (req.getLinkedCapaNumber()        != null) d.setLinkedCapaNumber(req.getLinkedCapaNumber());
        if (req.getRegulatoryReportable()    != null) d.setRegulatoryReportable(req.getRegulatoryReportable());
        if (req.getSiteHeadRequired()        != null) d.setSiteHeadRequired(req.getSiteHeadRequired());
        if (req.getCustomerCommentRequired() != null) d.setCustomerCommentRequired(req.getCustomerCommentRequired());
        if (req.getRegulatorySubmissionRequired() != null) d.setRegulatorySubmissionRequired(req.getRegulatorySubmissionRequired());
        if (req.getRegulatorySubmissionReference() != null)
            d.setRegulatorySubmissionReference(req.getRegulatorySubmissionReference().isBlank()
                    ? null : req.getRegulatorySubmissionReference().trim());
        if (req.getInvestigationSummary()    != null) d.setInvestigationSummary(HtmlSanitizer.sanitize(req.getInvestigationSummary()));

        // Stage 15A (Batch-7) — investigation technique + INV-number
        // stamping. The number is derived (INV-{deviationId zero-padded})
        // and set once, the first time an investigation narrative or
        // technique is captured. Reopen never re-stamps.
        if (req.getInvestigationTechniqueCode() != null) {
            d.setInvestigationTechniqueCode(req.getInvestigationTechniqueCode().isBlank()
                    ? null : req.getInvestigationTechniqueCode());
        }
        // P1 · Batch-3 — impacted-batches free-form block.
        if (req.getImpactedBatches() != null) {
            d.setImpactedBatches(req.getImpactedBatches().isBlank()
                    ? null : req.getImpactedBatches());
        }
        // P1 · Batch-7 — explicit reference fields + Area-Incharge flag.
        if (req.getBatchNumber()   != null)
            d.setBatchNumber(req.getBatchNumber().isBlank() ? null : req.getBatchNumber());
        if (req.getArNumber()      != null)
            d.setArNumber(req.getArNumber().isBlank() ? null : req.getArNumber());
        if (req.getEquipmentNo()   != null)
            d.setEquipmentNo(req.getEquipmentNo().isBlank() ? null : req.getEquipmentNo());
        if (req.getDocumentNo()    != null)
            d.setDocumentNo(req.getDocumentNo().isBlank() ? null : req.getDocumentNo());
        if (req.getInvestigationRequired() != null)
            d.setInvestigationRequired(req.getInvestigationRequired());
        // P1 · Batch-11 — Investigation phase marker.
        if (req.getInvestigationPhase() != null)
            d.setInvestigationPhase(req.getInvestigationPhase().isBlank()
                    ? null : req.getInvestigationPhase());
        boolean hasInvestigationContent =
                (d.getInvestigationSummary()        != null && !d.getInvestigationSummary().isBlank())
             || (d.getInvestigationTechniqueCode() != null);
        if (hasInvestigationContent
                && (d.getInvestigationNumber() == null || d.getInvestigationNumber().isBlank())
                && d.getId() != null) {
            d.setInvestigationNumber(String.format("INV-%06d", d.getId()));
        }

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

        // Phase 4 Stage 7D — repeat-record linking.
        // The UI passes repeatOfDeviationId; we validate it points at a
        // different, non-deleted Deviation and auto-denormalise the parent
        // record number so cross-link UI has it at hand. is_repeat is
        // flipped on implicitly when a parent is set.
        if (req.getRepeatOfDeviationId() != null) {
            Long parentId = req.getRepeatOfDeviationId();
            if (d.getId() != null && parentId.equals(d.getId())) {
                throw AppException.badRequest("A Deviation cannot repeat itself.");
            }
            Deviation parent = deviationRepository.findByIdAndIsDeletedFalse(parentId)
                    .orElseThrow(() -> AppException.notFound("Deviation", parentId));
            d.setRepeatOfDeviationId(parent.getId());
            d.setRepeatOfDeviationNumber(parent.getRecordNumber());
            d.setIsRepeat(true);
        } else if (Boolean.FALSE.equals(req.getIsRepeat())) {
            // Explicit un-link: wipe the stored parent + flag.
            d.setRepeatOfDeviationId(null);
            d.setRepeatOfDeviationNumber(null);
            d.setIsRepeat(false);
        }

        // Phase 4 Stage 7D — Critical QRM fields. Critical category
        // auto-flips qrm_required to TRUE; closure gate reads qrm_reference
        // + qrm_outcome. The Initiator / HOD can still fill QRM fields on
        // a non-Critical Deviation (defensive documentation), but the
        // close-side gate only enforces it for Critical.
        if (d.getCategory() != null
                && "critical".equalsIgnoreCase(d.getCategory().trim())) {
            d.setQrmRequired(true);
        } else if (req.getQrmRequired() != null) {
            d.setQrmRequired(req.getQrmRequired());
        }
        if (req.getQrmReference()   != null) d.setQrmReference(req.getQrmReference());
        if (req.getQrmOutcome()     != null) d.setQrmOutcome(HtmlSanitizer.sanitize(req.getQrmOutcome()));
        if (req.getQrmCompletedAt() != null) d.setQrmCompletedAt(req.getQrmCompletedAt());
    }

    /**
     * Phase 4 Stage 7G — complete one investigation phase.
     *
     * {@code phase} is PROBLEM / CONTAIN / ANALYSE / ACT. Stamps the
     * narrative, completion timestamp, and actor name onto the right
     * column pair, and advances {@code inv_current_phase} to the next
     * phase (or CLOSED when ACT is done). Phases must be completed in
     * order — the service rejects a jump-ahead unless SUPER_ADMIN.
     */
    @com.qms.module.audit.annotation.Audited(
            action = AuditAction.UPDATE, module = AuditModule.DEVIATION,
            entityType = "Deviation", entityIdArgIndex = 0,
            description = "Deviation investigation phase completed")
    @Transactional
    public DeviationResponse completeInvestigationPhase(Long id, String phase, String narrative) {
        Deviation d = findById(id);
        workflowEngine.requireCanEdit(d);
        if (d.isTerminal()) {
            throw AppException.badRequest("Cannot edit investigation on a " + d.getStatus() + " Deviation");
        }
        String p = phase == null ? "" : phase.trim().toUpperCase();
        if (narrative == null || narrative.isBlank()) {
            throw AppException.badRequest("A phase narrative is required.");
        }
        // Order check — don't skip a phase.
        java.util.List<String> order = java.util.List.of("PROBLEM", "CONTAIN", "ANALYSE", "ACT");
        int idx = order.indexOf(p);
        if (idx < 0) {
            throw AppException.badRequest("phase must be one of PROBLEM / CONTAIN / ANALYSE / ACT");
        }
        boolean isSuper = orgSecurity.isSuperAdmin();
        if (!isSuper) {
            for (int i = 0; i < idx; i++) {
                if (!phaseIsComplete(d, order.get(i))) {
                    throw AppException.badRequest(
                        "Complete the " + order.get(i) + " phase before advancing to " + p + ".");
                }
            }
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String actor = (auth != null && auth.isAuthenticated()) ? auth.getName() : "SYSTEM";
        LocalDateTime now = LocalDateTime.now();
        String clean = HtmlSanitizer.sanitize(narrative);
        switch (p) {
            case "PROBLEM" -> {
                d.setInvProblemNarrative(clean);
                d.setInvProblemCompletedAt(now);
                d.setInvProblemCompletedByName(actor);
            }
            case "CONTAIN" -> {
                d.setInvContainNarrative(clean);
                d.setInvContainCompletedAt(now);
                d.setInvContainCompletedByName(actor);
            }
            case "ANALYSE" -> {
                d.setInvAnalyseNarrative(clean);
                d.setInvAnalyseCompletedAt(now);
                d.setInvAnalyseCompletedByName(actor);
            }
            case "ACT" -> {
                d.setInvActNarrative(clean);
                d.setInvActCompletedAt(now);
                d.setInvActCompletedByName(actor);
            }
            default -> {}
        }
        d.setInvCurrentPhase(idx + 1 < order.size() ? order.get(idx + 1) : "COMPLETED");
        return toResponse(deviationRepository.save(d));
    }

    private boolean phaseIsComplete(Deviation d, String phase) {
        return switch (phase) {
            case "PROBLEM" -> d.getInvProblemCompletedAt() != null;
            case "CONTAIN" -> d.getInvContainCompletedAt() != null;
            case "ANALYSE" -> d.getInvAnalyseCompletedAt() != null;
            case "ACT"     -> d.getInvActCompletedAt() != null;
            default        -> false;
        };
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
        r.setRegulatorySubmissionRequired(d.getRegulatorySubmissionRequired());
        r.setRegulatorySubmissionReference(d.getRegulatorySubmissionReference());
        r.setInvestigationSummary(d.getInvestigationSummary());
        // Stage 15A (Batch-7) — technique code + stamped INV-number.
        r.setInvestigationTechniqueCode(d.getInvestigationTechniqueCode());
        r.setInvestigationNumber(d.getInvestigationNumber());
        // P1 · Batch-3 — impacted batches.
        r.setImpactedBatches(d.getImpactedBatches());
        // P1 · Batch-7 — explicit reference fields + Area-Incharge flag.
        r.setBatchNumber(d.getBatchNumber());
        r.setArNumber(d.getArNumber());
        r.setEquipmentNo(d.getEquipmentNo());
        r.setDocumentNo(d.getDocumentNo());
        r.setInvestigationRequired(d.getInvestigationRequired());
        // P1 · Batch-11 — Investigation phase marker.
        r.setInvestigationPhase(d.getInvestigationPhase());

        // Phase 4 Stage 7B — decorate taxonomy codes with display names.
        r.setQualitySystemCode(d.getQualitySystemCode());
        r.setImpactSubtypeCode(d.getImpactSubtypeCode());
        if (d.getQualitySystemCode() != null) {
            r.setQualitySystemName(ccTaxonomy.qsLabelMap().get(d.getQualitySystemCode()));
        }
        if (d.getImpactSubtypeCode() != null) {
            r.setImpactSubtypeName(ccTaxonomy.subtypeLabelMap().get(d.getImpactSubtypeCode()));
        }

        // Phase 4 Stage 7D — repeat-record + QRM fields.
        r.setRepeatOfDeviationId(d.getRepeatOfDeviationId());
        r.setRepeatOfDeviationNumber(d.getRepeatOfDeviationNumber());
        r.setIsRepeat(d.getIsRepeat());
        r.setQrmRequired(d.getQrmRequired());
        r.setQrmReference(d.getQrmReference());
        r.setQrmOutcome(d.getQrmOutcome());
        r.setQrmCompletedAt(d.getQrmCompletedAt());

        // Phase 4 Stage 7G — investigation 4-phase tracker.
        r.setInvCurrentPhase(d.getInvCurrentPhase());
        r.setInvProblemNarrative(d.getInvProblemNarrative());
        r.setInvProblemCompletedAt(d.getInvProblemCompletedAt());
        r.setInvProblemCompletedByName(d.getInvProblemCompletedByName());
        r.setInvContainNarrative(d.getInvContainNarrative());
        r.setInvContainCompletedAt(d.getInvContainCompletedAt());
        r.setInvContainCompletedByName(d.getInvContainCompletedByName());
        r.setInvAnalyseNarrative(d.getInvAnalyseNarrative());
        r.setInvAnalyseCompletedAt(d.getInvAnalyseCompletedAt());
        r.setInvAnalyseCompletedByName(d.getInvAnalyseCompletedByName());
        r.setInvActNarrative(d.getInvActNarrative());
        r.setInvActCompletedAt(d.getInvActCompletedAt());
        r.setInvActCompletedByName(d.getInvActCompletedByName());
        return r;
    }
}
