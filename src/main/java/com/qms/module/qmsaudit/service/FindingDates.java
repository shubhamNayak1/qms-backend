package com.qms.module.qmsaudit.service;

import com.qms.module.notification.due.DueSource;
import com.qms.module.qmsaudit.entity.AuditFinding;
import com.qms.module.qmsaudit.entity.AuditSchedule;
import com.qms.module.qmsaudit.repository.AuditFindingRepository;
import com.qms.module.qmsaudit.repository.AuditScheduleRepository;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Open audit findings, for their owners. */
@Component
@RequiredArgsConstructor
public class FindingDates implements DueSource {

    private final AuditFindingRepository  findings;
    private final AuditScheduleRepository audits;
    private final UserRepository          users;

    @Override
    public List<Due> due(LocalDate today) {
        List<AuditFinding> open = findings.findAllByStatusAndDueDateLessThanEqual(AuditFinding.Status.OPEN, today.plusDays(7)).stream()
                .filter(f -> DueSource.remindsOn(f.getDueDate(), today)).toList();
        Map<Long, AuditSchedule> of = audits.findAllById(open.stream().map(AuditFinding::getAuditId).distinct().toList()).stream()
                .collect(Collectors.toMap(AuditSchedule::getId, Function.identity()));
        List<Due> out = new ArrayList<>();
        for (AuditFinding f : open) {
            AuditSchedule a = of.get(f.getAuditId());
            if (a == null) continue;
            users.findByIdAndIsDeletedFalse(f.getOwnerId()).filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                    .ifPresent(u -> out.add(new Due(List.of(u), "Audit finding " + a.getRecordNumber() + "/" + f.getFindingNo() + ", " + f.getText(), f.getDueDate())));
        }
        return out;
    }
}
