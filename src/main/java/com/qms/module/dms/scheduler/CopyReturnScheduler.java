package com.qms.module.dms.scheduler;

import com.qms.common.util.ZoneIds;
import com.qms.module.dms.copy.*;
import com.qms.module.dms.event.DocumentEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Recalls reference copies after their last day, and chases copies that did not come back. */
@Slf4j
@Component
@RequiredArgsConstructor
public class CopyReturnScheduler {

    private final CopyService               service;
    private final DocumentCopyRepository    copies;
    private final ApplicationEventPublisher events;

    @Scheduled(cron = "${dms.copies.check-cron:0 10 8 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void check() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        int recalled = service.recallExpired(today);
        int late = 0;
        for (DocumentCopy c : copies.findByStatus(CopyStatus.RECALLED)) {
            // The day after, then once a week: to the keeper and to the person who issued it.
            if (!c.overdue(today) || (ChronoUnit.DAYS.between(c.getReturnBy(), today) - 1) % 7 != 0) continue;
            Set<Long> to = new HashSet<>();
            if (c.getCustodianId() != null) to.add(c.getCustodianId());
            if (c.getIssuedById() != null) to.add(c.getIssuedById());
            events.publishEvent(new DocumentEvent(DocumentEvent.Kind.COPY_OVERDUE, c.getDocumentId(), null,
                    c.getCopyNumber() + (c.place().isBlank() ? "" : ", " + c.place()) + ". Was due " + c.getReturnBy(), to));
            late++;
        }
        if (recalled + late > 0) log.info("Copies: {} recalled after their last day, {} reminders for late returns.", recalled, late);
    }
}
