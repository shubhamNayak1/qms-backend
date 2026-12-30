package com.qms.module.dms.scheduler;

import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.reading.*;
import com.qms.module.dms.repository.DocumentRepository;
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
import java.util.stream.Stream;

/**
 * Required reading and periodic reviews that nobody does: a reminder the day before,
 * the day after and then weekly; managers and the document owner hear of it once it is late for longer.
 */
@Component
@RequiredArgsConstructor
public class ReadingScheduler {

    private static final int READING_ESCALATES = 3, REVIEW_ESCALATES = 7;

    private final ReadingRuleRepository     rules;
    private final ReadingRepository         readings;
    private final ReadingService            service;
    private final DocumentRepository        documents;
    private final DmsPeople                 people;
    private final ApplicationEventPublisher events;

    @Scheduled(cron = "${dms.reading.due-cron:0 10 8 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void remind() {
        rules.findNumbersWithRules().forEach(service::bringUpToDate);   // people who joined or left since yesterday

        LocalDate today = LocalDate.now(ZoneIds.app());
        readings.findOpenDueBy(today.plusDays(1)).stream().collect(Collectors.groupingBy(Reading::getDocumentId)).forEach((doc, open) -> {
            tell(DocumentEvent.Kind.READ_SOON, doc, late(open, today, l -> l == -1), null);
            tell(DocumentEvent.Kind.READ_LATE, doc, late(open, today, l -> l > 0 && (l - 1) % 7 == 0), null);
            List<Reading> long_ = late(open, today, l -> l >= READING_ESCALATES && (l - READING_ESCALATES) % 7 == 0);
            if (long_.isEmpty()) return;
            // Each manager hears of their own people only; the owner hears of all.
            Map<Long, List<String>> to = new LinkedHashMap<>();
            for (Reading r : long_) {
                managerOf(r.getUserId()).ifPresent(m -> to.computeIfAbsent(m, x -> new ArrayList<>()).add(r.getUserName()));
            }
            documents.findById(doc).map(Document::getOwnerId).ifPresent(o -> to.put(o, long_.stream().map(Reading::getUserName).toList()));
            to.forEach((id, names) -> events.publishEvent(new DocumentEvent(DocumentEvent.Kind.READ_ESCALATED, doc, null,
                    "Not read yet by " + String.join(", ", names), Set.of(id))));
        });

        List<LocalDate> days = Stream.iterate(today.minusDays(REVIEW_ESCALATES), d -> d.minusDays(7)).limit(26).toList();
        for (Document d : documents.findReviewDueOn(days)) {
            Set<Long> to = managerOf(d.getOwnerId() != null ? d.getOwnerId() : d.getAuthorId()).map(Set::of).orElse(Set.of());
            if (!to.isEmpty()) events.publishEvent(new DocumentEvent(DocumentEvent.Kind.REVIEW_ESCALATED, d.getId(), null, "Owner: " + d.getOwnerName(), to));
        }
    }

    private void tell(DocumentEvent.Kind kind, Long doc, List<Reading> list, String note) {
        if (!list.isEmpty()) events.publishEvent(new DocumentEvent(kind, doc, null, note, list.stream().map(Reading::getUserId).collect(Collectors.toSet())));
    }

    private static List<Reading> late(List<Reading> open, LocalDate today, java.util.function.LongPredicate when) {
        return open.stream().filter(r -> when.test(ChronoUnit.DAYS.between(r.getDueOn(), today))).toList();
    }

    private Optional<Long> managerOf(Long id) { return people.findActive(id).map(User::getReportingManagerId); }
}
