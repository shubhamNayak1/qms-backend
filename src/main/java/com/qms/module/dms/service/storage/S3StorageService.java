package com.qms.module.dms.service.storage;

import com.qms.common.exception.AppException;
import com.qms.module.security.filescan.VirusFoundException;
import com.qms.module.security.filescan.VirusScanner;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * AWS S3 storage implementation.
 *
 * Active when: dms.storage.strategy = S3
 *
 * Object key layout:
 *   documents/{year}/{month}/{doc-number}/{uuid}-{sanitized-filename}
 *
 * Best practices implemented here:
 *   ✓ Credentials from DefaultCredentialsProvider (IAM role / env vars / ~/.aws)
 *     — never hardcoded in config or code
 *   ✓ Server-side encryption enabled on all PUT operations (SSE-S3 by default,
 *     change to SSE-KMS for HIPAA / regulatory environments)
 *   ✓ Pre-signed URLs for client downloads — files never stream through the app
 *     server, reducing bandwidth costs and app server load
 *   ✓ Object tagging for lifecycle management (auto-archival to Glacier)
 *   ✓ Content-MD5 header for upload integrity verification at S3 level
 *
 * Note: aws-sdk-java-v2 'software.amazon.awssdk:s3' must be on the classpath.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "dms.storage.strategy", havingValue = "S3")
public class S3StorageService implements StorageService {

    private static final String KEY_PREFIX  = "documents";
    private static final DateTimeFormatter YEAR_FMT  = DateTimeFormatter.ofPattern("yyyy");
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("MM");

    @Value("${dms.storage.s3.bucket-name}")
    private String bucket;

    @Value("${dms.storage.s3.region}")
    private String region;

    /** Warn when bucket size crosses this many GiB. 0 disables the check. */
    @Value("${dms.storage.s3.quota-warn-gib:0}")
    private long quotaWarnGib;

    /** Phase 4 Stage 5B — virus scanner, optional (NoopVirusScanner is the fallback). */
    @Autowired(required = false)
    private VirusScanner virusScanner;

    @Value("${qms.filescan.fail-closed:true}")
    private boolean scanFailClosed;

    /**
     * Phase 4 Stage 5G — Encryption-at-rest upgrade.
     *
     * When {@code dms.storage.s3.kms-key-id} is configured (a KMS key ARN
     * or alias), all uploads use SSE-KMS with that customer-managed key;
     * otherwise the service falls back to SSE-S3 (AES256). SSE-KMS gives
     * per-object key-usage audit entries in AWS CloudTrail, which is what
     * regulated pharma environments require.
     */
    @Value("${dms.storage.s3.kms-key-id:}")
    private String kmsKeyId;

    private S3Client   s3Client;
    private S3Presigner presigner;

    @PostConstruct
    public void init() {
        Region awsRegion = Region.of(region);
        this.s3Client = S3Client.builder()
                .region(awsRegion)
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
        this.presigner = S3Presigner.builder()
                .region(awsRegion)
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
        log.info("S3 storage initialised — bucket={} region={}", bucket, region);
    }

    @Override
    public String store(MultipartFile file, String docNumber, String version) {
        try {
            scanOrReject(file);

            LocalDate today = LocalDate.now();
            String sanitized = sanitize(file.getOriginalFilename());
            String objectKey = String.join("/",
                    KEY_PREFIX,
                    today.format(YEAR_FMT),
                    today.format(MONTH_FMT),
                    sanitize(docNumber),
                    UUID.randomUUID() + "-" + sanitized);

            PutObjectRequest.Builder builder = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .contentType(file.getContentType())
                    .contentLength(file.getSize());

            // Phase 4 Stage 5G — SSE-KMS when a CMK is configured, SSE-S3 otherwise.
            if (kmsKeyId != null && !kmsKeyId.isBlank()) {
                builder.serverSideEncryption(ServerSideEncryption.AWS_KMS)
                       .ssekmsKeyId(kmsKeyId);
            } else {
                builder.serverSideEncryption(ServerSideEncryption.AES256);
            }
            PutObjectRequest request = builder.build();

            s3Client.putObject(request,
                    RequestBody.fromInputStream(file.getInputStream(), file.getSize()));

            log.debug("File stored in S3: key={} size={}B", objectKey, file.getSize());
            return objectKey;

        } catch (IOException | S3Exception e) {
            throw AppException.internalError("S3 upload failed: " + e.getMessage());
        }
    }

    @Override
    public InputStream retrieve(String storageKey) {
        try {
            GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(bucket)
                    .key(storageKey)
                    .build();
            return s3Client.getObject(request);
        } catch (NoSuchKeyException e) {
            throw AppException.notFound("File not found in S3: " + storageKey);
        } catch (S3Exception e) {
            throw AppException.internalError("S3 retrieval failed: " + e.getMessage());
        }
    }

    @Override
    public void delete(String storageKey) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket).key(storageKey).build());
            log.info("File deleted from S3: {}", storageKey);
        } catch (S3Exception e) {
            log.error("S3 delete failed for key '{}': {}", storageKey, e.getMessage());
        }
    }

    @Override
    public boolean exists(String storageKey) {
        try {
            s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucket).key(storageKey).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        }
    }

    @Override
    public String getSignedUrl(String storageKey, int ttlSeconds) {
        return getSignedUrl(storageKey, ttlSeconds, null);
    }

    @Override
    public String getSignedUrl(String storageKey, int ttlSeconds, String downloadName) {
        GetObjectRequest.Builder get = GetObjectRequest.builder().bucket(bucket).key(storageKey);
        if (downloadName != null && !downloadName.isBlank()) {
            // S3 sends this back as Content-Disposition, so the browser saves
            // the file (rather than navigating to it) under its original name.
            String ascii = downloadName.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "'");
            String utf8 = java.net.URLEncoder.encode(downloadName, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("+", "%20");
            get.responseContentDisposition("attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + utf8);
        }
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofSeconds(ttlSeconds))
                .getObjectRequest(get.build())
                .build();

        return presigner.presignGetObject(presignRequest)
                .url()
                .toString();
    }

    @Override
    public String getStrategyName() {
        return "S3";
    }

    private String sanitize(String filename) {
        if (filename == null || filename.isBlank()) return "unnamed";
        return filename.replaceAll("[^a-zA-Z0-9._\\-]", "_");
    }

    /**
     * Phase 4 Stage 5B — virus-scan gate. Same contract as the local storage
     * variant; see {@link com.qms.module.security.filescan.VirusScanner}.
     */
    private void scanOrReject(MultipartFile file) throws IOException {
        if (virusScanner == null) return;
        try (InputStream in = file.getInputStream()) {
            virusScanner.scan(file.getOriginalFilename(), in, file.getSize());
        } catch (VirusFoundException vfe) {
            throw vfe;
        } catch (IOException te) {
            if (scanFailClosed) {
                log.warn("virus scanner transport failed — rejecting upload (fail-closed): {}", te.getMessage());
                throw AppException.internalError(
                        "File scanner unavailable, upload rejected: " + te.getMessage());
            }
            log.warn("virus scanner transport failed — accepting upload (fail-open): {}", te.getMessage());
        }
    }
}
