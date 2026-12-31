package com.qms.module.security.retention.service;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Phase 4 Stage 5C — nightly retention sweep.
 *
 * Runs at 02:30 app-timezone every day. Admin can trigger an ad-hoc run
 * via the {@code /run-now} endpoint. Legal-hold rows are skipped.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf(Product.QMS)
public class RetentionScheduler {

    private final RetentionPolicyService service;

    @Scheduled(cron = "0 30 2 * * *", zone = "${app.timezone:Asia/Kolkata}")
    public void nightlySweep() {
        try {
            service.runSweep();
        } catch (Exception e) {
            log.warn("retention sweep failed", e);
        }
    }
}
