package com.qms.module.qmsaudit.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.notification.entity.InAppNotification;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.notification.service.InAppNotificationService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.capa.dto.request.CapaRequest;
import com.qms.module.qms.capa.service.CapaService;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qmsaudit.entity.AuditFinding;
import com.qms.module.qmsaudit.entity.AuditFinding.Status;
import com.qms.module.qmsaudit.entity.AuditSchedule;
import com.qms.module.qmsaudit.enums.AuditScheduleStatus;
import com.qms.module.qmsaudit.repository.AuditFindingRepository;
import com.qms.module.qmsaudit.repository.AuditScheduleRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** The findings of an audit, one by one: who takes care, until when, and what came of it. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditFindingService {

    private final AuditFindingRepository   findings;
    private final AuditScheduleRepository  audits;
    private final UserRepository           users;
    private final OrgSecurityService       orgSecurity;
    private final InAppNotificationService inApp;
    private final QmsAccess                access;
    private final CapaService              capas;
    private final ApplicationEventPublisher events;
    private final EmailNotificationService emails;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    /** A finding was given to its owner. */
    public record Given(User owner, String audit, String title, AuditFinding finding) {}

    public record Entry(@NotNull(message = "Choose how serious it is.") AuditFinding.Severity severity,
                        @NotBlank(message = "Describe the finding.") String text,
                        @NotNull(message = "Choose an owner.") Long ownerId,
                        @NotNull(message = "Set a due date.") LocalDate dueDate) {}

    public List<AuditFinding> of(Long auditId) {
        audit(auditId);
        return findings.findAllByAuditIdOrderByFindingNo(auditId);
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS_AUDIT, entityType = "AuditFinding", description = "Audit finding recorded")
    @Transactional
    public AuditFinding add(Long auditId, Entry e) {
        AuditSchedule audit = audit(auditId);
        if (audit.getStatus() == AuditScheduleStatus.PLANNED) throw AppException.badRequest("Start the audit before you record findings.");
        if (audit.getStatus() == AuditScheduleStatus.CANCELLED) throw AppException.badRequest("This audit was cancelled.");
        User owner = owner(e.ownerId());
        AuditFinding f = findings.save(AuditFinding.builder().auditId(auditId).findingNo((int) findings.countByAuditId(auditId) + 1)
                .severity(e.severity()).text(e.text().trim()).ownerId(owner.getId()).ownerName(owner.getFullName()).dueDate(e.dueDate()).build());
        recount(audit);
        tell(owner, audit, f);
        return f;
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS_AUDIT, entityType = "AuditFinding", entityIdArgIndex = 0,
             description = "Audit finding changed")
    @Transactional
    public AuditFinding change(Long id, Entry e) {
        AuditFinding f = open(id);
        User owner = owner(e.ownerId());
        boolean handedOver = !owner.getId().equals(f.getOwnerId());
        f.setSeverity(e.severity());
        f.setText(e.text().trim());
        f.setOwnerId(owner.getId());
        f.setOwnerName(owner.getFullName());
        f.setDueDate(e.dueDate());
        if (handedOver) tell(owner, audit(f.getAuditId()), f);
        return findings.save(f);
    }

    @Audited(action = AuditAction.CLOSE, module = AuditModule.QMS_AUDIT, entityType = "AuditFinding", entityIdArgIndex = 0,
             description = "Audit finding closed")
    @Transactional
    public AuditFinding close(Long id, String outcome) { return decide(id, Status.CLOSED, outcome, "Say what was done about it."); }

    @Audited(action = AuditAction.VOID, module = AuditModule.QMS_AUDIT, entityType = "AuditFinding", entityIdArgIndex = 0,
             description = "Audit finding withdrawn")
    @Transactional
    public AuditFinding withdraw(Long id, String reason) {
        AuditFinding f = decide(id, Status.VOID, reason, "Say why the finding is withdrawn.");
        recount(audit(f.getAuditId()));
        return f;
    }

    /** Raises a CAPA for the finding; its owner carries it and the CAPA then follows its own workflow. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS_AUDIT, entityType = "AuditFinding", entityIdArgIndex = 0,
             description = "CAPA raised from an audit finding")
    @Transactional
    public AuditFinding raiseCapa(Long id) {
        AuditFinding f = open(id);
        if (f.getCapaId() != null) throw AppException.badRequest("This finding already has " + f.getCapaNumber() + ".");
        access.require(QmsRecordType.CAPA, QmsAction.CREATE);
        AuditSchedule audit = audit(f.getAuditId());
        User owner = owner(f.getOwnerId());
        CapaRequest r = new CapaRequest();
        String title = "Audit finding " + audit.getRecordNumber() + "/" + f.getFindingNo() + ": " + f.getText().replaceAll("\\s+", " ");
        r.setTitle(title.length() > 255 ? title.substring(0, 254) + "…" : title);
        r.setDescription("Finding " + f.getFindingNo() + " of audit " + audit.getRecordNumber() + " (" + audit.getTitle() + "):\n" + f.getText());
        r.setPriority(switch (f.getSeverity()) {
            case CRITICAL -> Priority.CRITICAL;
            case MAJOR -> Priority.HIGH;
            case MINOR -> Priority.MEDIUM;
            case OBSERVATION -> Priority.LOW;
        });
        r.setCapaOrigin("NEW");
        r.setSource("Audit");
        r.setReferenceDocumentNo(audit.getRecordNumber());
        r.setDepartmentId(owner.getDepartmentId());
        r.setDepartment(owner.getDepartment());
        r.setAssignedToId(owner.getId());
        var capa = capas.create(r);
        f.setCapaId(capa.getId());
        f.setCapaNumber(capa.getRecordNumber());
        return findings.save(f);
    }

    // ── Helpers ───────────────────────────────────────────────

    private AuditFinding decide(Long id, Status status, String text, String missing) {
        AuditFinding f = open(id);
        if (text == null || text.isBlank()) throw AppException.badRequest(missing);
        f.setStatus(status);
        f.setOutcome(text.trim());
        f.setDecidedByName(orgSecurity.currentUser().map(User::getFullName).orElse("SYSTEM"));
        f.setDecidedAt(LocalDateTime.now());
        return findings.save(f);
    }

    /** The number the audit list shows follows from the findings themselves. */
    private void recount(AuditSchedule audit) {
        audit.setFindings(String.valueOf(findings.countByAuditIdAndStatusNot(audit.getId(), Status.VOID)));
        audits.save(audit);
    }

    private void tell(User owner, AuditSchedule audit, AuditFinding f) {
        inApp.enqueue(owner.getId(), "AUDIT_FINDING", InAppNotification.Severity.INFO, QmsRecordType.AUDIT_SCHEDULE.name(), audit.getId(),
                audit.getRecordNumber(), "Audit finding " + audit.getRecordNumber() + "/" + f.getFindingNo() + ", due " + f.getDueDate(), f.getText(), null);
        if (orgSecurity.currentUser().map(u -> !u.getId().equals(owner.getId())).orElse(true)) events.publishEvent(new Given(owner, audit.getRecordNumber(), audit.getTitle(), f));
    }

    /** After it is saved, so a mail problem never holds up the finding. */
    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void mail(Given g) {
        AuditFinding f = g.finding();
        emails.notifyUser("QUALITY_DUE", g.owner(), Map.of("headline", "Audit finding " + g.audit() + "/" + f.getFindingNo() + " was given to you",
                "message", "You take care of this finding of the audit \"" + g.title() + "\". It is due on " + f.getDueDate() + ".", "details", f.getText(), "deepLink", baseUrl + "/dashboard"));
    }

    private AuditFinding open(Long id) {
        AuditFinding f = findings.findById(id).orElseThrow(() -> AppException.notFound("Audit finding", id));
        if (f.getStatus() != Status.OPEN) throw AppException.badRequest("This finding is already " + f.getStatus().name().toLowerCase() + ".");
        return f;
    }

    private AuditSchedule audit(Long id) { return audits.findById(id).orElseThrow(() -> AppException.notFound("Audit Schedule", id)); }

    private User owner(Long id) {
        return users.findById(id).filter(u -> Boolean.TRUE.equals(u.getIsActive()) && !Boolean.TRUE.equals(u.getIsSystem()))
                .orElseThrow(() -> AppException.badRequest("Choose an active person as the owner."));
    }
}
