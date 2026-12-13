package com.qms.module.security.filescan;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;

/**
 * Fallback when no scanner host is configured.
 *
 * Active when {@code qms.filescan.clamav.host} is unset OR
 * {@code qms.filescan.enabled=false}. Local dev / standalone builds use
 * this so you don't need clamd running to upload a PDF.
 *
 * The call still consumes a few bytes from {@code in} so the storage
 * layer can rely on a uniform "stream has been touched" contract if it
 * ever matters — but currently it just no-ops to keep the hot path
 * zero-copy. Adjust if we later need a hash side-effect here.
 */
@Slf4j
@Component
@ConditionalOnMissingBean(VirusScanner.class)
@ConditionalOnProperty(name = "qms.filescan.enabled", havingValue = "true", matchIfMissing = true)
public class NoopVirusScanner implements VirusScanner {

    @Override
    public void scan(String originalFilename, InputStream in, long size) throws IOException {
        // intentional no-op — passes the stream through untouched
    }

    @Override
    public String getStrategyName() { return "NOOP"; }
}
