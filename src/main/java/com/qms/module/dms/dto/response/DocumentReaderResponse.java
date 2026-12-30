package com.qms.module.dms.dto.response;

import java.time.LocalDateTime;

/** One person's reading of a controlled document. acknowledgedAt is null until they confirm it. */
public record DocumentReaderResponse(String username, LocalDateTime lastDownloadedAt, LocalDateTime acknowledgedAt) {}
