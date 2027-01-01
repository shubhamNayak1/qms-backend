package com.qms.module.dms.overview;

import com.qms.module.dms.relation.Dependents;
import com.qms.module.dms.relation.RelationCheck;
import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsAction;
import com.qms.module.dms.copy.*;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentDownloadLog;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.enums.ApprovalStep;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.repository.DocumentDownloadLogRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.dms.workflow.DocumentWorkflowService;
import com.qms.module.notification.dto.NotificationCategory;
import com.qms.module.notification.dto.NotificationItem;
import com.qms.module.notification.dto.NotificationSeverity;
import com.qms.module.dms.change.ChangeDtos;
import com.qms.module.dms.change.ChangeRequest;
import com.qms.module.dms.change.ChangeService;
import com.qms.module.notification.service.BellSource;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/** Documents that wait for the signed-in person. Worked out live, so an item goes away once it is done. */
@Service
@Order(2)
@RequiredArgsConstructor
public class DmsBellService implements BellSource {

    private static final int WARN_DAYS = 30;

    private final DocumentRepository            documents;
    private final DocumentDownloadLogRepository downloads;
    private final DocumentAccessService         access;
    private final DmsAccess                     permissions;
    private final DmsPeople                     people;
    private final DocumentCopyRepository        copies;
    private final CopyRequestRepository         requests;
    private final ChangeService                 changes;
    private final Dependents                    dependents;
    private final com.qms.module.dms.reading.ReadingService reading;

    @Override
    @Transactional(readOnly = true)
    public List<NotificationItem> items(Reader reader) {
        Long me = reader.id();
        LocalDate today = reader.today();
        List<NotificationItem> out = new ArrayList<>();
        List<Document> all = documents.findAll(access.readableSpec()).stream()
                .filter(d -> !Boolean.TRUE.equals(d.getIsDeleted())).toList();
        Set<Long> corrected = all.stream().filter(d -> d.getStatus() != DocumentStatus.WITHDRAWN)
                .map(Document::getParentId).filter(Objects::nonNull).collect(Collectors.toSet());
        // Documents I confirmed reading, by number and by version.
        List<DocumentDownloadLog> read = downloads.findByUserIdAndAcknowledgedAtIsNotNull(me);
        Set<String> readNumbers = read.stream().map(DocumentDownloadLog::getDocNumber).collect(Collectors.toSet());
        Set<Long> readVersions = read.stream().map(DocumentDownloadLog::getDocumentId).collect(Collectors.toSet());
        boolean check = permissions.has(DmsAction.CHECK);
        Map<Long, LocalDate> toRead = reading.openOf(me).stream().collect(Collectors.toMap(r -> r.getDocumentId(), r -> r.getDueOn()));
        Set<Long> actingFor = people.actingFor(me);
        boolean approve = permissions.has(DmsAction.APPROVE), publish = permissions.has(DmsAction.PUBLISH);

        for (Document d : all) {
            boolean owner = me.equals(d.getOwnerId() != null ? d.getOwnerId() : d.getAuthorId());
            boolean author = me.equals(d.getAuthorId());
            switch (d.getStatus()) {
                case UNDER_REVIEW -> {
                    boolean review = d.currentStep() == ApprovalStep.REVIEW;
                    if ((review ? check : approve) && !author && DocumentWorkflowService.isAsked(d, actingFor) && !DocumentWorkflowService.hasApproved(d, me)) {
                        out.add(item(d, d.getStepDueOn() != null && d.getStepDueOn().isBefore(today) ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING,
                                "is waiting for your " + (review ? "review." : "approval."), (review ? "Pass it on" : "Approve it") + " or return it for changes", d.getStepDueOn(), today));
                    }
                }
                case APPROVED -> {
                    if (publish && !d.isScheduled()) {
                        out.add(item(d, NotificationSeverity.INFO, "is approved but not effective yet.", "Set its effective date", null, today));
                    }
                    if (toRead.containsKey(d.getId())) {
                        LocalDate due = toRead.get(d.getId());
                        out.add(item(d, due.isBefore(today) ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING, "must be read by you before it is effective.", "Read it and confirm", due, today));
                    }
                }
                case REJECTED -> {
                    if ((owner || author) && !corrected.contains(d.getId())) {
                        out.add(item(d, NotificationSeverity.WARNING, "was returned: " + d.getRejectionReason(), "Upload a corrected version", null, today));
                    }
                }
                case EFFECTIVE -> {
                    if (approve && d.needsEmergencyCheck() && !author && !me.equals(d.getEmergencyById())) {
                        out.add(item(d, NotificationSeverity.CRITICAL, "is in use without approval after an emergency release.", "Approve or refuse it", d.getEmergencyCheckBy(), today));
                    }
                    if (owner && d.getReviewDate() != null && !d.getReviewDate().isAfter(today.plusDays(WARN_DAYS))) {
                        out.add(item(d, NotificationSeverity.WARNING, d.getReviewDate().isBefore(today)
                                ? "is overdue for its periodic review." : "is due for its periodic review.",
                                "Record the review, or start a new version", d.getReviewDate(), today));
                    }
                    if (owner && d.getExpiryDate() != null && !d.getExpiryDate().isAfter(today.plusDays(WARN_DAYS))) {
                        out.add(item(d, ChronoUnit.DAYS.between(today, d.getExpiryDate()) <= 7
                                ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING,
                                "expires soon.", "Start a new version to keep it in use", d.getExpiryDate(), today));
                    }
                    if (toRead.containsKey(d.getId())) {
                        LocalDate due = toRead.get(d.getId());
                        out.add(item(d, due.isBefore(today) ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING, "must be read by you.", "Read it and confirm", due, today));
                    } else if (Boolean.TRUE.equals(d.getIsControlled()) && readNumbers.contains(d.getDocNumber()) && !readVersions.contains(d.getId())) {
                        out.add(item(d, NotificationSeverity.INFO, "replaces a version you confirmed reading.", "Download it, read it and confirm", null, today));
                    }
                }
                default -> { }
            }
        }
        for (ChangeDtos.View c : changes.toDo()) {
            boolean decide = c.actions().contains("decide");
            out.add(NotificationItem.builder().id(c.id()).recordNumber(c.number()).title(c.title())
                    .message(decide ? c.requestedByName() + (c.kind() == ChangeRequest.Kind.NEW ? " asks for a new document." : c.kind() == ChangeRequest.Kind.CHANGE ? " asks to change this document." : " asks to retire this document.")
                            : c.actions().contains("answer") ? "Someone needs more information before the change can be decided." : "The change was accepted and needs something from you.")
                    .severity(c.overdue() || c.urgent() ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING).category(NotificationCategory.DMS).module("DOCUMENT").status(c.status().name())
                    .dueDate(c.wantedBy()).overdue(c.overdue()).actionRequired(decide ? "Accept or decline it" : c.actions().contains("answer") ? "Answer the question" : "Finish your action or upload the version")
                    .link("/dms?view=changes&change=" + c.id()).createdAt(c.requestedAt()).build());
        }
        for (RelationCheck c : dependents.openChecks()) {
            dependents.inUse(c.getDocNumber()).filter(d -> me.equals(d.getOwnerId() != null ? d.getOwnerId() : d.getAuthorId())).ifPresent(d -> out.add(NotificationItem.builder()
                    .id(d.getId()).recordNumber(d.getDocNumber()).title(d.getTitle()).message("It depends on " + c.getOtherNumber() + ": " + c.getWhat() + ".")
                    .severity(NotificationSeverity.WARNING).category(NotificationCategory.DMS).module("DOCUMENT").status(d.getStatus().name())
                    .actionRequired("Check whether your document must change").link("/dms?doc=" + d.getId() + "&tab=related").createdAt(c.getSince()).build()));
        }
        boolean manage = permissions.has(DmsAction.ISSUE_COPY);
        for (DocumentCopy c : copies.findByCustodianIdOrderByIdDesc(me)) {
            if (c.getStatus() == CopyStatus.RECALLED) {
                out.add(copyItem(c.getId(), c.getCopyNumber(), c.getStatus().name(), NotificationSeverity.CRITICAL,
                        "This copy must not be used any more. " + c.getRecallReason() + ".", "Return or destroy it and record that", c.getReturnBy(), today, c.getRecalledAt()));
            } else if (c.getStatus() == CopyStatus.ISSUED && c.getReceivedAt() == null) {
                out.add(copyItem(c.getId(), c.getCopyNumber(), c.getStatus().name(), NotificationSeverity.INFO,
                        "This copy was issued to you.", "Confirm that you received it", null, today, c.getIssuedAt()));
            }
        }
        if (manage) {
            for (DocumentCopy c : copies.findByStatus(CopyStatus.RECALLED)) {
                if (c.overdue(today) && !me.equals(c.getCustodianId())) {
                    out.add(copyItem(c.getId(), c.getCopyNumber(), c.getStatus().name(), NotificationSeverity.WARNING,
                            "Not returned" + (c.place().isBlank() ? "." : " by " + c.place() + "."), "Find out where the copy is", c.getReturnBy(), today, c.getRecalledAt()));
                }
            }
            for (CopyRequest r : requests.findByStatusOrderByRequestedAtAsc(CopyRequest.Status.OPEN)) {
                String number = documents.findById(r.getDocumentId()).map(Document::getDocNumber).orElse("");
                out.add(copyItem(r.getId(), number, r.getStatus().name(), NotificationSeverity.INFO,
                        r.getRequestedByName() + " asks for " + (r.getQuantity() == 1 ? "a copy." : r.getQuantity() + " copies."),
                        "Issue it or decline", null, today, r.getRequestedAt()));
            }
        }
        return out;
    }

    private static NotificationItem copyItem(Long id, String number, String status, NotificationSeverity severity, String message, String todo,
                                             LocalDate due, LocalDate today, java.time.LocalDateTime since) {
        return NotificationItem.builder().id(id).recordNumber(number).title("Document copy").message(message)
                .severity(severity).category(NotificationCategory.DMS).module("DOCUMENT").status(status)
                .dueDate(due).overdue(due != null && due.isBefore(today)).actionRequired(todo).link("/dms?view=copies").createdAt(since).build();
    }

    private static NotificationItem item(Document d, NotificationSeverity severity, String what, String todo, LocalDate due, LocalDate today) {
        return NotificationItem.builder()
                .id(d.getId()).recordNumber(d.getDocNumber()).title(d.getTitle())
                .message("Version " + d.getVersion() + " " + what)
                .severity(severity).category(NotificationCategory.DMS).module("DOCUMENT").status(d.getStatus().name())
                .dueDate(due).overdue(due != null && due.isBefore(today))
                .actionRequired(todo).link("/dms?doc=" + d.getId()).createdAt(d.getCreatedAt())
                .build();
    }
}
