package com.qms.module.qms.common.notify;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.notification.due.DueSource;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.entity.QmsCapaAssessment;
import com.qms.module.qms.common.entity.QmsDepartmentActionItem;
import com.qms.module.qms.common.entity.QmsDepartmentComment;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.repository.QmsCapaAssessmentRepository;
import com.qms.module.qms.common.repository.QmsDepartmentActionItemRepository;
import com.qms.module.qms.common.service.QmsDepartmentActionItemService;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import com.qms.module.qms.register.RegisterDates;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Effectiveness checks of CAPAs, action plans and the dates of the quality registers. */
@Component
@RequiredArgsConstructor
public class QualityDates implements DueSource {

    private final QmsNextPeople                     nextPeople;
    private final QmsCapaAssessmentRepository       checks;
    private final QmsDepartmentActionItemRepository actions;
    private final QmsRecordLookupService            records;
    private final RegisterDates                     registers;

    @Override
    public List<Due> due(LocalDate today) {
        QmsNextPeople.Crew crew = nextPeople.crew();
        List<Due> out = new ArrayList<>();

        for (Object[] row : checks.findOpenUntil(today.plusDays(7))) {
            QmsCapaAssessment a = (QmsCapaAssessment) row[0];
            Capa c = (Capa) row[1];
            if (DueSource.remindsOn(a.getDueDate(), today))
                out.add(new Due(crew.who(p -> p.has(QmsRecordType.CAPA, QmsAction.DEPT_EFFECTIVENESS_SUBMIT) && p.inDepartment(c.getDepartmentId())),
                        "Effectiveness check " + a.getSequenceNo() + " of " + c.getRecordNumber() + ", " + c.getTitle(), a.getDueDate()));
        }

        for (Object[] row : actions.findOpenUntil(today.plusDays(7))) {
            QmsDepartmentActionItem a = (QmsDepartmentActionItem) row[0];
            QmsDepartmentComment c = (QmsDepartmentComment) row[1];
            LocalDate due = QmsDepartmentActionItemService.effectiveDeadline(a);
            if (!DueSource.remindsOn(due, today)) continue;
            QmsRecord r = records.findByTypeAndId(c.getRecordType(), c.getRecordId());
            if (QmsAccess.isFinished(r.getStatus())) continue;
            out.add(new Due(crew.who(p -> p.has(c.getRecordType(), QmsAction.DEPT_COMMENT) && p.inDepartment(c.getDepartmentId())),
                    "Action plan " + String.format("AI-%06d", a.getId()) + " of " + r.getRecordNumber() + ", " + a.getDescription(), due));
        }

        // Work on equipment and at suppliers has to be booked, so a month ahead as well.
        Map<String, List<User>> keepers = new HashMap<>();
        for (RegisterDates.Due d : registers.until(today.plusDays(30))) {
            if (!DueSource.remindsOn(d.due(), today) && ChronoUnit.DAYS.between(today, d.due()) != 30) continue;
            User owner = crew.named(d.owner());
            List<User> all = keepers.computeIfAbsent(d.register().getFilePermission(), crew::holding);
            Set<User> to = new LinkedHashSet<>(owner == null || d.due().isBefore(today) ? all : List.of());
            if (owner != null) to.add(owner);
            out.add(new Due(to, d.what() + " of " + d.number() + ", " + d.name(), d.due()));
        }
        return out;
    }
}
