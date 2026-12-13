package com.qms.module.security.filescan;

import java.io.IOException;
import java.io.InputStream;

/**
 * Phase 4 Stage 5B — pluggable virus-scan contract for all uploads.
 *
 * Storage services (local + S3) call {@link #scan(String, InputStream, long)}
 * before writing bytes. A positive match throws {@link VirusFoundException};
 * the storage layer propagates that so the caller gets HTTP 400 with the
 * signature name instead of persisting the infected payload.
 *
 * Two implementations ship:
 *   {@code NoopVirusScanner} — pass-through, active unless a scanner host
 *                              is configured. Kept so local dev doesn't need
 *                              a daemon running.
 *   {@code ClamAvScanner}    — connects to a clamd instance over TCP using
 *                              the INSTREAM command (standard protocol).
 *                              Active when {@code qms.filescan.clamav.host}
 *                              is set.
 */
public interface VirusScanner {

    /**
     * Scan the given stream. Implementations should consume the stream fully
     * — callers must not reuse the stream after this returns.
     *
     * @param originalFilename  for log + exception messages
     * @param in                the upload stream
     * @param size              declared content length (bytes); &lt;=0 if unknown
     * @throws VirusFoundException if the scanner reports a hit
     * @throws IOException         on transport errors talking to the scanner
     */
    void scan(String originalFilename, InputStream in, long size)
            throws VirusFoundException, IOException;

    /** Strategy name, for logs + health endpoints. */
    String getStrategyName();
}
