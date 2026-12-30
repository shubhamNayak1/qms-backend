package com.qms.module.dms.scheduler;

import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.workflow.DocumentWorkflowService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Reviews and approvals with a deadline: a reminder the day before, the day after
 * and then weekly; from the third late day also their managers and the author hear of it.
 */
@Component
@RequiredArgsConstructor
public class ApprovalDueScheduler {

    private static final int ESCALATE_AFTER = 3;

    private final DocumentRepository        documents;
    private final DmsPeople                 people;
    private final ApplicationEventPublisher events;

    @Scheduled(cron = "${dms.approval.due-cron:0 20 8 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void remind() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        for (Document d : documents.findStepsDueBy(today.plusDays(1))) {
            if (today.equals(d.getStepToldOn())) continue;
            long late = ChronoUnit.DAYS.between(d.getStepDueOn(), today);
            if (late == -1 || (late > 0 && (late - 1) % 7 == 0)) {
                d.setStepToldOn(today);
                events.publishEvent(DocumentEvent.of(late < 0 ? DocumentEvent.Kind.STEP_SOON : DocumentEvent.Kind.STEP_LATE, d.getId(), null,
                        "Due " + d.getStepDueOn()));
            } else if (late >= ESCALATE_AFTER && (late - ESCALATE_AFTER) % 7 == 0) {
                d.setStepToldOn(today);
                List<DocumentApproval> waiting = DocumentWorkflowService.pendingOf(d);
                Set<Long> to = waiting.stream().map(a -> people.findActive(a.getApproverId()).map(User::getReportingManagerId).orElse(null))
                        .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
                if (d.getAuthorId() != null) to.add(d.getAuthorId());
                if (d.getOwnerId() != null) to.add(d.getOwnerId());
                events.publishEvent(new DocumentEvent(DocumentEvent.Kind.STEP_ESCALATED, d.getId(), null, "Was due " + d.getStepDueOn()
                        + (waiting.isEmpty() ? "" : ". Waiting for " + waiting.stream().map(DocumentApproval::getApproverName).collect(Collectors.joining(", "))), to));
            }
        }
        for (Document d : documents.findEmergencyChecksDueBefore(today)) {
            if (today.equals(d.getStepToldOn())) continue;
            d.setStepToldOn(today);
            events.publishEvent(DocumentEvent.of(DocumentEvent.Kind.EMERGENCY_LATE, d.getId(), null, d.getEmergencyReason()));
        }
    }
}
