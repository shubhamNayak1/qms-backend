package com.qms.module.qms.qrm.service;

import com.qms.module.qms.qrm.entity.Risk;

/**
 * Phase 3 Block #3 — RPN + level derivation. Stateless so every write-path
 * (new risk, risk rescore, control post-score) can route through the same
 * banding rules.
 */
public final class RiskScoring {
    /** From this score on a risk is high. */
    public static final int SERIOUS = 50;

    private RiskScoring() {}

    public static int rpn(int severity, int occurrence, int detectability) {
        return clamp(severity) * clamp(occurrence) * clamp(detectability);
    }

    public static Risk.RiskLevel bandFor(int rpn) {
        if (rpn >= 100) return Risk.RiskLevel.CRITICAL;
        if (rpn >= SERIOUS)  return Risk.RiskLevel.HIGH;
        if (rpn >= 25)  return Risk.RiskLevel.MEDIUM;
        return Risk.RiskLevel.LOW;
    }

    private static int clamp(int v) {
        return Math.max(1, Math.min(5, v));
    }
}
