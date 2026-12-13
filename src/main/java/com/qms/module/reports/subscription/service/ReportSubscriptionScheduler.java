package com.qms.module.reports.subscription.service;

import com.qms.common.util.ZoneIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 10D — fires due report subscriptions at 08:00
 * Asia/Kolkata. The service handles idempotency via next_due_at
 * advancement, so a container restart is safe.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReportSubscriptionScheduler {

    private final ReportSubscriptionService service;

    @Scheduled(cron = "0 0 8 * * *", zone = "${app.timezone:Asia/Kolkata}")
    public void runDue() {
        LocalDateTime at = LocalDateTime.now(ZoneIds.app());
        int ok = service.runDue(at);
        if (ok > 0) log.info("Report subscriptions fired: {}", ok);
    }
}
