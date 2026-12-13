package com.qms.module.user.delegation.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Phase 4 Stage 4 Block #2 — delegation lifecycle sweep.
 *
 * Runs every 5 minutes. Promotes SCHEDULED → ACTIVE once the window
 * opens and ACTIVE → EXPIRED once it closes. Idempotent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DelegationLifecycleScheduler {

    private final UserDelegationService service;

    @Scheduled(cron = "0 */5 * * * *", zone = "${app.timezone:Asia/Kolkata}")
    public void sweep() {
        try {
            service.runLifecycleSweep();
        } catch (Exception e) {
            log.warn("delegation lifecycle sweep failed", e);
        }
    }
}
