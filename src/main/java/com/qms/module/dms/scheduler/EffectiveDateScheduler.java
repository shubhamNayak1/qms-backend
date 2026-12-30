package com.qms.module.dms.scheduler;

import com.qms.common.util.ZoneIds;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * Makes documents effective on their scheduled date and supersedes the version
 * they replace. Runs every hour, so a run missed during a restart is caught up.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EffectiveDateScheduler {

    private final DocumentRepository documentRepository;
    private final DocumentService    documentService;

    @Scheduled(cron = "${dms.effective.cron:0 1 * * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void activateDue() {
        for (Long id : documentRepository.findScheduledDue(LocalDate.now(ZoneIds.app()))) {
            try {
                documentService.activateScheduled(id);
            } catch (RuntimeException e) {
                log.error("Document {} could not be made effective on its scheduled date", id, e);
            }
        }
    }
}
