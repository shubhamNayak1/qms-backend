package com.qms.module.security.filescan;

import com.qms.common.exception.AppException;
import org.springframework.http.HttpStatus;

/**
 * Thrown by a {@link VirusScanner} when the scan returns a positive match.
 * Mapped to HTTP 400 so the caller can surface the signature name in the UI.
 */
public class VirusFoundException extends AppException {
    public VirusFoundException(String filename, String signature) {
        super(HttpStatus.BAD_REQUEST, "VIRUS_FOUND",
              "Upload rejected — malware detected in " + filename + ": " + signature);
    }
}
