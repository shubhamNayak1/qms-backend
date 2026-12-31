package com.qms.module.security.alcoa.service;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Phase 4 Stage 5F — weekly ALCOA+ self-audit sweep.
 *
 * Runs at 03:30 app-timezone every Monday. Admin can also trigger an
 * on-demand run via the controller /run-now endpoint for inspection
 * cycles.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf(Product.QMS)
public class AlcoaAuditScheduler {

    private final AlcoaAuditService service;

    @Scheduled(cron = "0 30 3 * * MON", zone = "${app.timezone:Asia/Kolkata}")
    public void weeklyRun() {
        try {
            service.runNow();
        } catch (Exception ex) {
            log.warn("ALCOA+ weekly run failed", ex);
        }
    }
}
