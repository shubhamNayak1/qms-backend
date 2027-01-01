package com.qms.module.qms.common.notify;

import com.qms.common.enums.QmsStatus;
import com.qms.common.util.CodeWords;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.qms.changecontrol.export.ChangeControlPdfReportService;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.service.QmsRecordLookupService;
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
