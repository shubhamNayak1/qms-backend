package com.qms.module.dms.event;

import com.qms.module.dms.access.DmsAction;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.entity.DocumentDownloadLog;
import com.qms.module.dms.enums.AccessLevel;
import com.qms.module.dms.enums.ApprovalStep;
import com.qms.module.dms.workflow.DocumentWorkflowService;
import com.qms.module.dms.repository.DocumentDownloadLogRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.notification.entity.InAppNotification;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.notification.service.InAppNotificationService;
import com.qms.module.user.entity.User;
import com.qms.module.dms.change.ChangeEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Emails people about their documents after the change is saved, and keeps the message in the bell's history. The bell lists
 * the work that waits for someone by itself (DmsBellService).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentNotifier {

    private final DocumentRepository            documents;
    private final DocumentDownloadLogRepository downloads;
    private final DmsPeople                     people;
    private final com.qms.module.dms.reading.ReadingRepository readings;
    private final EmailNotificationService      emails;
    private final InAppNotificationService      inApp;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(DocumentEvent e) {
        try {
            Document doc = documents.findById(e.documentId()).orElse(null);
            if (doc != null) tell(e, doc);
        } catch (RuntimeException ex) {
            log.warn("Notification {} for document {} failed: {}", e.kind(), e.documentId(), ex.getMessage());
        }
    }

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(ChangeEvent e) {
        for (Long id : e.people()) {
            if (id == null || id.equals(e.actorId())) continue;
            people.findActive(id).ifPresent(u -> emails.notifyUser("DOCUMENT_ACTION", u, Map.of("headline", e.headline(), "message", e.message(),
                    "documentNumber", e.number(), "version", "—", "documentTitle", e.title(),
                    "note", e.note() == null || e.note().isBlank() ? "—" : e.note(), "deepLink", baseUrl + "/dms?view=changes&change=" + e.requestId())));
        }
    }

    private void tell(DocumentEvent e, Document doc) {
        Set<Long> own = ids(doc.getOwnerId(), doc.getAuthorId());
        Set<Long> owner = ids(doc.getOwnerId() != null ? doc.getOwnerId() : doc.getAuthorId());
        switch (e.kind()) {
            case SUBMITTED, REVIEWED -> action(e, doc, approvers(doc), step(doc) + " needed",
                    "A document is waiting for your " + step(doc).toLowerCase(java.util.Locale.ROOT) + dueText(doc));
            case STEP_SOON -> action(e, doc, approvers(doc), step(doc) + " due tomorrow", "A document still waits for you" + dueText(doc));
            case STEP_LATE -> action(e, doc, approvers(doc), step(doc) + " overdue", "A document still waits for you" + dueText(doc));
            case STEP_ESCALATED -> action(e, doc, e.people(), step(doc) + " overdue", "The " + step(doc).toLowerCase(java.util.Locale.ROOT) + " of a document is late.");
            case ASKED_TO_APPROVE -> action(e, doc, people.withStandIns(e.people()), step(doc) + " needed", "You were asked to " + (doc.currentStep() == ApprovalStep.REVIEW ? "review" : "approve") + " a document" + dueText(doc));
            case RETURNED -> status(e, doc, own, "Returned for changes", "Your document was returned. Upload a corrected version.");
            case APPROVED -> {
                action(e, doc, holders(doc, DmsAction.PUBLISH), "Ready to make effective",
                        "A document is approved and waits for its effective date.");
                Set<Long> rest = new LinkedHashSet<>(own);
                rest.removeAll(holders(doc, DmsAction.PUBLISH));
                status(e, doc, rest, "Approved", "Your document was approved.");
            }
            case EMERGENCY, EMERGENCY_LATE -> {
                Set<Long> to = holders(doc, DmsAction.APPROVE);
                to.remove(doc.getAuthorId());
                to.remove(doc.getEmergencyById());
                action(e, doc, to, e.kind() == DocumentEvent.Kind.EMERGENCY ? "Approve after emergency release" : "Approval overdue after emergency release",
                        "A document is in use without approval. Approve or refuse it by " + doc.getEmergencyCheckBy() + ".");
            }
            case SCHEDULED -> status(e, doc, own, "Effective date set", "Your document becomes effective on " + doc.getEffectiveDate() + ".");
            case WITHDRAWN -> { }   // the training hears of it
            case NOT_ALL_READ -> action(e, doc, owner, "In use, but not read by everyone", "Your document is effective, and some people have not confirmed reading it.");
            case EFFECTIVE -> {
                status(e, doc, own, "Now effective", "Your document is now effective.");
                Set<Long> readers = earlierReaders(doc);
                readers.removeAll(own);
                readers.removeIf(id -> readings.findByDocumentIdAndUserId(doc.getId(), id).isPresent());   // they are asked to read it anyway
                action(e, doc, readers, "New version to read",
                        "A new version replaces a document you confirmed reading. Download it, read it and confirm.");
            }
            case OWNER_CHANGED -> status(e, doc, owner, "You own a document", "You are now the owner of this document and look after its periodic review.");
            case REVIEW_SOON -> action(e, doc, owner, "Review due soon", "Your document is due for periodic review on " + doc.getReviewDate() + ".");
            case REVIEW_DUE -> action(e, doc, owner, "Review due", "The periodic review of your document was due on " + doc.getReviewDate() + ".");
            case REVIEW_ESCALATED -> action(e, doc, e.people(), "Review overdue", "The periodic review of a document was due on " + doc.getReviewDate() + " and is still open.");
            case READ_ASKED -> action(e, doc, e.people(), "Please read", "Read this document and confirm that you understood it" + readBy(doc, e) + "."
                    + (doc.isEffective() ? "" : " It is approved and not in use yet; until then the current version applies."));
            case READ_SOON -> action(e, doc, e.people(), "Reading due tomorrow", "You were asked to read a document. Please read it and confirm.");
            case READ_LATE -> action(e, doc, e.people(), "Reading overdue", "You were asked to read a document. Please read it and confirm.");
            case READ_ESCALATED -> action(e, doc, e.people(), "Reading overdue", "People who must read a document are late.");
            case EXPIRES_SOON -> action(e, doc, owner, "Expires soon", "Your document expires on " + doc.getExpiryDate() + ". Start a new version to keep it in use.");
            case COPY_ISSUED -> action(e, doc, e.people(), "Copy for you", "You keep a copy of a document. Confirm that you received it.");
            case COPY_RECALLED -> action(e, doc, e.people(), "Copy recalled", "A copy must not be used any more. Return or destroy it and record that in the DMS.");
            case COPY_OVERDUE -> action(e, doc, e.people(), "Copy not returned", "A recalled copy is overdue.");
            case COPY_REQUESTED -> action(e, doc, holders(doc, DmsAction.ISSUE_COPY), "Copy requested", "Someone needs a controlled copy.");
            case COPY_DECLINED -> status(e, doc, e.people(), "Copy request declined", "Your request for a copy was declined.");
            case RELATED_CHANGED -> action(e, doc, owner, "Related document changed", "A document that yours depends on changed. Check whether yours must change, too.");
            case EXPIRED -> status(e, doc, own, "Expired", "Your document passed its expiry date and is now obsolete.");
        }
    }

    private String readBy(Document doc, DocumentEvent e) {
        return e.people().stream().findFirst().flatMap(id -> readings.findByDocumentIdAndUserId(doc.getId(), id)).map(r -> ", by " + r.getDueOn()).orElse("");
    }

    // ── Who ──────────────────────────────────────────────────

    private static String step(Document doc) { return doc.currentStep() == ApprovalStep.REVIEW ? "Review" : "Approval"; }

    private static String dueText(Document doc) { return doc.getStepDueOn() == null ? "." : ", due " + doc.getStepDueOn() + "."; }

    /** The people chosen for the current step and those who stand in for them, or else everyone who may take it. */
    private Set<Long> approvers(Document doc) {
        Set<Long> named = DocumentWorkflowService.askedNow(doc).stream()
                .map(DocumentApproval::getApproverId).collect(Collectors.toCollection(LinkedHashSet::new));
        if (!named.isEmpty()) return people.withStandIns(named);
        Set<Long> all = holders(doc, doc.currentStep() == ApprovalStep.REVIEW ? DmsAction.CHECK : DmsAction.APPROVE);
        all.remove(doc.getAuthorId());
        all.removeIf(id -> DocumentWorkflowService.hasApproved(doc, id));
        return all;
    }

    /** People with the permission who can also open the document. */
    private Set<Long> holders(Document doc, DmsAction action) {
        List<User> list = people.allowedTo(action);
        if (doc.getAccessLevel() == AccessLevel.TOP_SECRET) {
            Set<Long> open = ids(doc.getOwnerId(), doc.getAuthorId());
            doc.getApprovals().forEach(a -> open.add(a.getApproverId()));
            list = list.stream().filter(u -> open.contains(u.getId())
                    || u.getRoles().stream().anyMatch(r -> "SUPER_ADMIN".equals(r.getName()))).toList();
        }
        return list.stream().map(User::getId).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** People who confirmed reading an earlier version. */
    private Set<Long> earlierReaders(Document doc) {
        if (!Boolean.TRUE.equals(doc.getIsControlled())) return new LinkedHashSet<>();
        return downloads.findByDocNumberAndAcknowledgedAtIsNotNull(doc.getDocNumber()).stream()
                .filter(l -> !doc.getId().equals(l.getDocumentId()))
                .map(DocumentDownloadLog::getUserId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<Long> ids(Long... ids) {
        return Arrays.stream(ids).filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    // ── What ─────────────────────────────────────────────────

    private void action(DocumentEvent e, Document doc, Set<Long> to, String headline, String message) {
        send("DOCUMENT_ACTION", e, doc, to, headline, message);
    }

    private void status(DocumentEvent e, Document doc, Set<Long> to, String headline, String message) {
        send("DOCUMENT_STATUS", e, doc, to, headline, message);
    }

    private void send(String template, DocumentEvent e, Document doc, Set<Long> to, String headline, String message) {
        String path = e.kind().name().startsWith("COPY_") ? "/dms?view=copies" : "/dms?doc=" + doc.getId() + (e.kind() == DocumentEvent.Kind.RELATED_CHANGED ? "&tab=related" : "");
        for (Long id : to) {
            if (id.equals(e.actorId())) continue;
            User u = people.findActive(id).orElse(null);
            if (u == null) continue;
            emails.notifyUser(template, u, Map.of(
                    "headline", headline, "message", message, "documentNumber", doc.getDocNumber(),
                    "version", doc.getVersion(), "documentTitle", doc.getTitle(),
                    "note", e.note() == null || e.note().isBlank() ? "—" : e.note(), "deepLink", baseUrl + path));
            inApp.enqueue(id, template, InAppNotification.Severity.INFO, InAppNotificationService.DOCUMENT, doc.getId(), doc.getDocNumber(),
                    doc.getDocNumber() + " · " + headline, doc.getTitle() + ". " + message, path);
        }
    }
}
