package com.qms.module.qms.common.notify;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.util.CodeWords;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.qms.changecontrol.export.ChangeControlPdfReportService;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import com.qms.module.qms.duty.RecordDuties;
import com.qms.module.user.entity.User;
import com.qms.module.user.service.SignerNames;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.*;

/** Mails about a record: to the people whose turn it is, and the news to whoever raised it or has it assigned. */
@Slf4j
@Component
@RequiredArgsConstructor
public class QmsMails {

    private final QmsNextPeople            nextPeople;
    private final QmsRecordLookupService   records;
    private final EmailNotificationService emails;
    private final SignerNames              names;
    private final RecordDuties             duties;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    /** After the change is saved, so a mail problem never holds up the record. */
    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(QmsTurn t) {
        try {
            QmsRecord r = t.record() != null ? t.record() : records.findByTypeAndId(t.type(), t.id());
            if (r.getId() == null || Boolean.TRUE.equals(r.getIsDeleted())) return;
            boolean askedStage = r.getStatus() == QmsStatus.PENDING_DEPT_COMMENT || r.getStatus() == QmsStatus.PENDING_ATTACHMENTS;
            if (t.who() != QmsTurn.Who.NEXT && !askedStage) return;   // the step itself tells them later
            QmsNextPeople.Crew crew = nextPeople.crew();
            List<User> next = switch (t.who()) {
                case NEXT -> crew.next(r);
                case DEPARTMENT -> crew.next(r, a -> a.inDepartment(t.department()));
                case FILE_CHECKER -> crew.next(r, a -> a.has(r.getRecordType(), QmsAction.HEAD_QA_ATTACHMENT_APPROVAL));
                case NEXT_WHEN_DONE -> crew.departmentsDone(r) ? crew.next(r) : List.of();
            };
            Set<Long> told = new HashSet<>();
            for (User u : next) {
                if (!told.add(u.getId()) || u.getUsername().equals(t.actor())) continue;
                Map<String, Object> v = facts(r);
                v.put("actor", names.fullName(t.actor()));
                emails.notifyUser("RECORD_ACTION_NEEDED", u, v);
            }
            if (t.previous() == null) return;
            // Notices and reports this step made due; a temporary change is asked for when its end is near.
            Set<RecordDuties.Key> before = new HashSet<>();
            duties.openAt(r, t.previous()).forEach(d -> before.add(d.key()));
            for (RecordDuties.Duty d : duties.openAt(r, r.getStatus())) {
                if (before.contains(d.key()) || d.key() == RecordDuties.Key.CAPA || d.key() == RecordDuties.Key.TEMPORARY) continue;
                crew.who(a -> RecordDuties.may(a, r, d.key())).forEach(u -> duty(r, d, u));
            }
            for (Long id : new LinkedHashSet<>(Arrays.asList(r.getRaisedById(), r.getAssignedToId()))) {
                User u = crew.person(id);
                if (u == null || !told.add(id) || u.getUsername().equals(t.actor())) continue;
                Map<String, Object> v = facts(r);
                v.put("previousStatus", ChangeControlPdfReportService.humanStatus(t.previous()));
                v.put("newStatus", v.get("status"));
                v.put("actor", names.fullName(t.actor()));
                emails.notifyUser("RECORD_STATUS_CHANGED", u, v);
            }
        } catch (RuntimeException ex) {
            log.warn("Mail about {} #{} failed: {}", t.type(), t.id(), ex.getMessage());
        }
    }

    /** A draft that was made for somebody else to fill in. */
    public record HandedOver(QmsRecordType type, Long id, Long userId, String actor) {}

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(HandedOver h) {
        try {
            User u = nextPeople.crew().person(h.userId());
            if (u == null || u.getUsername().equals(h.actor())) return;
            Map<String, Object> v = facts(records.findByTypeAndId(h.type(), h.id()));
            v.put("actor", names.fullName(h.actor()));
            emails.notifyUser("RECORD_ACTION_NEEDED", u, v);
        } catch (RuntimeException ex) {
            log.warn("Mail about {} #{} failed: {}", h.type(), h.id(), ex.getMessage());
        }
    }

    void duty(QmsRecord r, RecordDuties.Duty d, User u) {
        Map<String, Object> v = facts(r);
        v.put("duty", d.text());
        v.put("dueDate", d.due() == null ? "—" : d.due().toString());
        emails.notifyUser("RECORD_DUTY", u, v);
    }

    /** What every mail about a record says. */
    Map<String, Object> facts(QmsRecord r) {
        Map<String, Object> v = new HashMap<>();
        v.put("recordType", CodeWords.of(r.getRecordType()));
        v.put("recordNumber", text(r.getRecordNumber()));
        v.put("recordTitle", text(r.getTitle()));
        v.put("category", text(r.getCategory()));
        v.put("status", ChangeControlPdfReportService.humanStatus(r.getStatus()));
        v.put("dueDate", r.getTargetCompletionDate() == null ? "—" : r.getTargetCompletionDate().toString());
        v.put("deepLink", baseUrl + "/qms/" + r.getRecordType().name().toLowerCase(Locale.ROOT).replace('_', '-') + "/" + r.getId());
        return v;
    }

    private static String text(String s) { return s == null || s.isBlank() ? "—" : s; }
}
