package com.qms.module.dms.text;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reads new files for the search, a few at a time, so that uploads stay quick. */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentTextScheduler {

    private final DocumentTextRepository texts;
    private final DocumentTextService    service;

    @Scheduled(fixedDelayString = "${dms.text.delay-ms:30000}", initialDelayString = "${dms.text.initial-delay-ms:60000}")
    public void readNewFiles() {
        for (Long id : texts.findWaiting(10)) {
            try { service.take(id); } catch (RuntimeException ex) { log.warn("Text of document {} not stored: {}", id, ex.getMessage()); }
        }
    }
}
