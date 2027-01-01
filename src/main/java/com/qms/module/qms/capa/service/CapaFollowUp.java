package com.qms.module.qms.capa.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.qms.capa.dto.request.CapaRequest;
import com.qms.module.qms.capa.dto.response.CapaResponse;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.notify.QmsMails;
import com.qms.module.qms.common.service.QmsCapaAssessmentService;
import com.qms.module.qms.register.RegisterCapa;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.util.List;

/** The CAPA that has to follow when a check finds a CAPA not effective. */
@Service
@RequiredArgsConstructor
public class CapaFollowUp {

    private final CapaRepository            repo;
    private final CapaService               capas;
    private final QmsCapaAssessmentService  checks;
    private final QmsAccess                 access;
    private final RegisterCapa              owners;
    private final com.qms.module.org.service.OrgSecurityService org;
    private final ApplicationEventPublisher events;

    /** {@code people} is filled for whoever may raise it. */
    public record State(boolean needed, Long capaId, String number, String status, List<RegisterCapa.Person> people) {}

    public record Wish(String reason, Long assignedToId) {}

    @Transactional(readOnly = true)
    public State state(Long id) {
        Capa capa = capa(id);
        access.requireView(capa);
        Capa next = checks.followUp(id);
        boolean needed = next == null && checks.foundNotEffective(id) && capa.getStatus() != QmsStatus.EFFECTIVENESS_VERIFIED;
        boolean mayRaise = needed && access.me().has(QmsRecordType.CAPA, QmsAction.QA_EFFECTIVENESS_REVIEW);
        return new State(needed, next == null ? null : next.getId(), next == null ? null : next.getRecordNumber(),
                next == null ? null : next.getStatus().name(), mayRaise ? owners.people() : List.of());
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.CAPA, entityType = "Capa", entityIdArgIndex = 0,
             description = "Follow-up CAPA raised, the CAPA was not effective")
    @Transactional
    public CapaResponse raise(Long id, Wish wish) {
        access.require(QmsRecordType.CAPA, QmsAction.QA_EFFECTIVENESS_REVIEW);
        Capa old = capa(id);
        if (!state(id).needed()) throw AppException.badRequest("This CAPA does not need a follow-up CAPA.");
        Long who = wish == null ? null : wish.assignedToId();
        if (owners.people().stream().noneMatch(p -> p.id().equals(who))) throw AppException.badRequest("Choose who fills in the CAPA: a person who may create and submit CAPAs.");
        if (wish.reason() == null || wish.reason().isBlank()) throw AppException.badRequest("Write down why the CAPA did not work.");

        CapaRequest r = new CapaRequest();
        String title = "[From " + old.getRecordNumber() + "] " + old.getTitle();
        r.setTitle(title.length() > 255 ? title.substring(0, 254) + "…" : title);
        r.setDescription("<p>" + HtmlUtils.htmlEscape(old.getRecordNumber() + " was found not effective.\n\n" + wish.reason().trim(), "UTF-8").replace("\n", "<br>") + "</p>");
        r.setProductName(old.getProductName());
        r.setBatchNumber(old.getBatchNumber());
        r.setDepartmentId(old.getDepartmentId());
        r.setDepartment(old.getDepartment());
        r.setPriority(old.getPriority());
        r.setCapaOrigin("EXISTING");
        r.setSource("Internal");
        r.setParentRecordType(QmsRecordType.CAPA.name());
        r.setParentRecordId(id);
        r.setParentRecordNumber(old.getRecordNumber());
        r.setReferenceDocumentNo(old.getRecordNumber());
        r.setAssignedToId(who);
        CapaResponse made = capas.create(r);
        old.setFollowUpCapaId(made.getId());
        repo.saveAndFlush(old);
        checks.followUpRaised(id);
        events.publishEvent(new QmsMails.HandedOver(QmsRecordType.CAPA, made.getId(), who, org.currentUser().map(u -> u.getUsername()).orElse(null)));
        AuditContextHolder.set(AuditContext.builder().description("Follow-up CAPA " + made.getRecordNumber() + " raised, the CAPA was not effective").build());
        return made;
    }

    private Capa capa(Long id) {
        return repo.findById(id).filter(c -> !Boolean.TRUE.equals(c.getIsDeleted())).orElseThrow(() -> AppException.notFound("CAPA", id));
    }
}
