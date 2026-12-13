package com.qms.module.mobile.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Phase 3 Block #13 — a thin, mobile-friendly row for "pending my action".
 * The RN companion app uses these to show the inbox and deep-link.
 */
@Data
@Builder
@AllArgsConstructor
public class MobileInboxItem {
    private String        recordType;    // CAPA / DEVIATION / INCIDENT / CHANGE_CONTROL / MARKET_COMPLAINT / OOS / RECALL
    private Long          id;
    private String        recordNumber;
    private String        title;
    private String        status;
    private String        priority;
    private LocalDateTime raisedAt;
    private Long          daysOpen;
}
