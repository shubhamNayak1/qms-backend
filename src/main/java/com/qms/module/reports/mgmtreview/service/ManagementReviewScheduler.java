package com.qms.module.reports.mgmtreview.service;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.module.reports.mgmtreview.entity.ManagementReview;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * Phase 4 Stage 10B — monthly Management Review generator.
 *
 * Runs at 06:00 Asia/Kolkata on the 1st of each month and writes a row
 * for the previous calendar month. The service's idempotency guard
 * (findMonthlyForPeriod) keeps a container restart from double-posting.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf(Product.QMS)
public class ManagementReviewScheduler {

    private final ManagementReviewService service;

    @Scheduled(cron = "0 0 6 1 * *", zone = "${app.timezone:Asia/Kolkata}")
    public void monthlyRun() {
        LocalDate[] w = ManagementReviewService.previousMonthWindow();
        try {
            var row = service.generate(w[0], w[1], ManagementReview.Kind.MONTHLY);
            log.info("Management Review generated: {} ({} to {})",
                    row.getReportNumber(), w[0], w[1]);
        } catch (Exception e) {
            log.warn("Management Review monthly run failed for {} to {}: {}",
                    w[0], w[1], e.getMessage());
        }
    }
}
