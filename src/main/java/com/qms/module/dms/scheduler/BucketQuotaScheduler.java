package com.qms.module.dms.scheduler;

import com.qms.common.product.PartOf;
import com.qms.module.dms.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.util.Optional;

/**
 * Bucket-quota alert — Phase 2 Block #9.
 *
 * Once a day at 02:15, totals the S3 object sizes under the configured
 * bucket and warns in the log when the total crosses the configured
 * threshold. Log-only by design: a connected monitor (Datadog, CloudWatch,
 * any log drain) can key an alert off the WARN line. We stay out of the
 * paging business ourselves.
 *
 * Only active when dms.storage.strategy = S3 AND the threshold is > 0.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "dms.storage.strategy", havingValue = "S3")
@RequiredArgsConstructor
@PartOf({})
public class BucketQuotaScheduler {

    private final StorageService storageService;

    @Value("${dms.storage.s3.bucket-name}")
    private String bucket;

    @Value("${dms.storage.s3.quota-warn-gib:0}")
    private long quotaWarnGib;

    @Scheduled(cron = "${dms.storage.s3.quota-check-cron:0 15 2 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void checkBucketQuota() {
        if (quotaWarnGib <= 0) {
            log.debug("Bucket quota check skipped — quota-warn-gib is 0.");
            return;
        }

        Optional<S3Client> s3 = resolveClient();
        if (s3.isEmpty()) {
            log.debug("Bucket quota check skipped — no S3Client reachable from storage layer.");
            return;
        }

        try {
            long totalBytes = 0;
            long count = 0;
            String continuation = null;
            do {
                ListObjectsV2Request.Builder b = ListObjectsV2Request.builder().bucket(bucket);
                if (continuation != null) b.continuationToken(continuation);
                var resp = s3.get().listObjectsV2(b.build());
                for (S3Object o : resp.contents()) {
                    totalBytes += o.size() != null ? o.size() : 0L;
                    count++;
                }
                continuation = Boolean.TRUE.equals(resp.isTruncated()) ? resp.nextContinuationToken() : null;
            } while (continuation != null);

            double totalGib = totalBytes / (1024.0 * 1024.0 * 1024.0);
            if (totalGib >= quotaWarnGib) {
                log.warn("S3 BUCKET QUOTA: {} — {} objects, {} GiB (threshold {} GiB).",
                        bucket, count, String.format("%.2f", totalGib), quotaWarnGib);
            } else {
                log.info("S3 bucket size OK — {} objects, {} GiB (threshold {} GiB).",
                        count, String.format("%.2f", totalGib), quotaWarnGib);
            }
        } catch (Exception e) {
            log.warn("Bucket quota check failed: {}", e.getMessage());
        }
    }

    private Optional<S3Client> resolveClient() {
        // We don't want to recreate an S3Client here — if the storage bean
        // happens to be an S3StorageService, reach into it for its client.
        try {
            var cls = storageService.getClass();
            if (!"S3StorageService".equals(cls.getSimpleName())) return Optional.empty();
            var f = cls.getDeclaredField("s3Client");
            f.setAccessible(true);
            Object val = f.get(storageService);
            return val instanceof S3Client ? Optional.of((S3Client) val) : Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
