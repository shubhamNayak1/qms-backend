package com.qms.common.enums;

/**
 * Identifies the QMS sub-module type.
 * Used for record number prefixes, dashboard grouping, and audit module tagging.
 */
public enum QmsRecordType {
    CAPA             ("CAPA"),
    DEVIATION        ("DEV"),
    INCIDENT         ("INC"),
    CHANGE_CONTROL   ("CC"),
    MARKET_COMPLAINT ("MAC"),
    AUDIT_SCHEDULE   ("AUD"),
    // Phase 3 Block #1 — Out-of-Specification lab investigation
    OOS              ("OOS");

    private final String prefix;

    QmsRecordType(String prefix) { this.prefix = prefix; }

    public String getPrefix() { return prefix; }
}
