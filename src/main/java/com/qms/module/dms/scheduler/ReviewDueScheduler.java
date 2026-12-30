package com.qms.module.dms.scheduler;

import com.qms.module.dms.entity.Document;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.DocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Block #16 — periodic document review reminders.
 *
 * Fires once a day at 07:40 (configurable). Finds EFFECTIVE documents whose
 * reviewDate has passed and that have not yet been flagged, then stamps
 * reviewDueNotifiedAt so the WARN line fires exactly once per cycle. A
 * downstream email / in-app notification can key off the new timestamp.
 *
 * We deliberately don't change the document status here — the controller
 * decides whether to re-open for review or extend. This is a reminder, not
 * an automated transition.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReviewDueScheduler {

    private final DocumentRepository documentRepository;
    private final org.springframework.context.ApplicationEventPublisher events;

    @Scheduled(cron = "${dms.review.scheduler.cron:0 40 7 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void flagOverdueReviews() {
        LocalDate today = LocalDate.now(com.qms.common.util.ZoneIds.app());
        List<Document> due = documentRepository.findReviewDueUnnotified(today);
        if (due.isEmpty()) {
            log.debug("Review-due scheduler: no documents past their review date.");
            return;
        }
        LocalDateTime now = com.qms.common.util.ZoneIds.nowApp();
        for (Document d : due) {
            d.setReviewDueNotifiedAt(now);
            events.publishEvent(DocumentEvent.of(DocumentEvent.Kind.REVIEW_DUE, d.getId(), null, null));
            log.warn("DOC REVIEW DUE: {} ({}) — reviewDate={} (owner={})",
                    d.getDocNumber(), d.getTitle(),
                    d.getReviewDate(), d.getOwnerName());
        }
        documentRepository.saveAll(due);
        log.info("Review-due scheduler: flagged {} document(s).", due.size());
    }
}
