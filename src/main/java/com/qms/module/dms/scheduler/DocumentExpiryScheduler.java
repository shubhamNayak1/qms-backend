package com.qms.module.dms.scheduler;

import com.qms.common.util.ZoneIds;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * Every morning: makes documents obsolete once their expiry date has passed,
 * and reminds owners of reviews and expiry dates that are coming up. Reviews
 * whose date has come are handled by ReviewDueScheduler.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentExpiryScheduler {

    private static final List<Integer> REVIEW_NOTICE_DAYS = List.of(30, 7);
    private static final List<Integer> EXPIRY_NOTICE_DAYS = List.of(30, 7, 1);

    private final DocumentRepository        documentRepository;
    private final DocumentService           documentService;
    private final ApplicationEventPublisher events;

    @Scheduled(cron = "${dms.expiry.check-cron:0 0 8 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void checkDocumentExpiry() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        for (Document doc : documentRepository.findExpired(today)) {
            try {
                documentService.expire(doc.getId());
            } catch (RuntimeException e) {
                log.error("Expired document {} v{} could not be made obsolete", doc.getDocNumber(), doc.getVersion(), e);
            }
        }
        documentRepository.findReviewDueOn(REVIEW_NOTICE_DAYS.stream().map(n -> today.plusDays(n)).toList())
                .forEach(d -> events.publishEvent(DocumentEvent.of(DocumentEvent.Kind.REVIEW_SOON, d.getId(), null, null)));
        documentRepository.findExpiringOn(EXPIRY_NOTICE_DAYS.stream().map(n -> today.plusDays(n)).toList())
                .forEach(d -> events.publishEvent(DocumentEvent.of(DocumentEvent.Kind.EXPIRES_SOON, d.getId(), null, null)));
    }
}
