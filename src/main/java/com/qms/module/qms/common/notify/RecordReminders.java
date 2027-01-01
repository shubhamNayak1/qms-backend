package com.qms.module.qms.common.notify;

import com.qms.common.enums.QmsStatus;
import com.qms.common.util.ZoneIds;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.changecontrol.entity.ChangeControl;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.complaint.entity.MarketComplaint;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.incident.entity.Incident;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Target dates of open records, every morning: a reminder 7, 3 and 1 days before to whoever the record
 * waits for; once it is late, the day after and then weekly to them, the head of the record's department
 * and the assigned person's manager.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecordReminders {

    private static final List<Class<? extends QmsRecord>> RECORDS =
            List.of(Capa.class, Deviation.class, Incident.class, ChangeControl.class, MarketComplaint.class);

    private final EntityManager            em;
    private final QmsNextPeople            nextPeople;
    private final QmsMails                 mails;
    private final EmailNotificationService emails;
    private final DepartmentRepository     departments;
    private final com.qms.module.qms.duty.RecordDuties duties;

    @Value("${qms.notify.due-soon.days:7,3,1}")
    private Set<Long> daysBefore;

    @Scheduled(cron = "${qms.notify.due-cron:0 0 7 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void remind() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        QmsNextPeople.Crew crew = nextPeople.crew();
        for (QmsRecord r : open()) {
            long late = ChronoUnit.DAYS.between(r.getTargetCompletionDate(), today);
            if (daysBefore.contains(-late)) {
                waiting(crew, r).forEach(u -> emails.notifyUser("RECORD_DUE_SOON", u, with(r, "daysLeft", -late)));
            } else if (late > 0 && (late - 1) % 7 == 0) {
                overdue(crew, r, late);
            }
        }
        // Reports to an authority and the end of temporary changes, at the same distances.
        duties.allOpen().forEach((r, open) -> open.forEach(d -> {
            if (d.due() == null) return;
            long late = ChronoUnit.DAYS.between(d.due(), today);
            if (daysBefore.contains(-late) || late == 0 || (late > 0 && (late - 1) % 7 == 0))
                crew.who(a -> com.qms.module.qms.duty.RecordDuties.may(a, r, d.key())).forEach(u -> mails.duty(r, d, u));
        }));
    }

    private void overdue(QmsNextPeople.Crew crew, QmsRecord r, long late) {
        Map<User, String> to = new LinkedHashMap<>();
        Collection<User> waiting = waiting(crew, r);
        waiting.forEach(u -> to.put(u, "asked to take the next step"));
        if (r.getDepartmentId() != null) departments.findByIdAndIsDeletedFalse(r.getDepartmentId()).map(d -> crew.person(d.getHodUserId()))
                .ifPresent(u -> to.putIfAbsent(u, "the head of the department"));
        User assigned = crew.person(r.getAssignedToId());
        User manager = assigned == null ? null : crew.person(assigned.getReportingManagerId());
        if (manager != null) to.putIfAbsent(manager, "the manager of " + assigned.getFullName());
        to.forEach((u, role) -> {
            Map<String, Object> v = with(r, "daysOverdue", late);
            v.put("assigneeName", waiting.stream().map(User::getFullName).collect(Collectors.joining(", ")));
            v.put("recipientRole", role);
            emails.notifyUser("RECORD_OVERDUE_ESCALATION", u, v);
        });
    }

    /** Whoever may take the next step and the assigned person; the raiser when that is nobody. */
    private static Collection<User> waiting(QmsNextPeople.Crew crew, QmsRecord r) {
        Set<User> to = new LinkedHashSet<>(crew.next(r));
        Optional.ofNullable(crew.person(r.getAssignedToId())).ifPresent(to::add);
        if (to.isEmpty()) Optional.ofNullable(crew.person(r.getRaisedById())).ifPresent(to::add);
        return to;
    }

    private Map<String, Object> with(QmsRecord r, String key, long days) {
        Map<String, Object> v = mails.facts(r);
        v.put(key, String.valueOf(days));
        return v;
    }

    private List<QmsRecord> open() {
        List<QmsRecord> out = new ArrayList<>();
        for (Class<? extends QmsRecord> c : RECORDS) {
            out.addAll(em.createQuery("SELECT r FROM " + c.getSimpleName() + " r WHERE r.isDeleted = false AND r.targetCompletionDate IS NOT NULL", c).getResultList());
        }
        out.removeIf(r -> r.getStatus() == QmsStatus.REJECTED || QmsAccess.isFinished(r.getStatus()));
        return out;
    }
}
