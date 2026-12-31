package com.qms.module.reports.bi;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phase 3 Block #14 — refresh materialized views that back BI dashboards.
 *
 * REFRESH MATERIALIZED VIEW CONCURRENTLY can only run when there is a
 * UNIQUE index on the view. Our current views don't have one (the UNION
 * ALL makes id collisions possible across modules), so we do a plain
 * REFRESH inside a short transaction. Downstream dashboards see a
 * momentary read lock, which is fine for a 15-minute cadence.
 *
 * Cron runs on the app timezone (Block #23).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf(Product.QMS)
public class BiRefreshRunner {

    @PersistenceContext
    private final EntityManager em;

    @Scheduled(cron = "0 */15 * * * *", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void refresh() {
        long t0 = System.currentTimeMillis();
        try {
            em.createNativeQuery("REFRESH MATERIALIZED VIEW bi_qms_records").executeUpdate();
            em.createNativeQuery("REFRESH MATERIALIZED VIEW bi_qms_monthly").executeUpdate();
            em.createNativeQuery("REFRESH MATERIALIZED VIEW bi_qms_dept_load").executeUpdate();
            em.createNativeQuery("REFRESH MATERIALIZED VIEW bi_risk_trending").executeUpdate();
            log.info("BI views refreshed in {} ms", System.currentTimeMillis() - t0);
        } catch (Exception e) {
            log.warn("BI refresh failed: {}", e.getMessage());
        }
    }
}
