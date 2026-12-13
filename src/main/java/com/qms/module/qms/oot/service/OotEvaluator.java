package com.qms.module.qms.oot.service;

import com.qms.common.util.ZoneIds;
import com.qms.module.qms.oot.entity.OotRule;
import com.qms.module.qms.oot.entity.OotSignal;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 3 Block #2 — stateless OOT evaluator.
 *
 * Given a rule and the observed value (plus optional recent history for
 * run-rule / CUSUM), decides whether a signal fires and of what kind.
 * The service persists the resulting signal and stamps the severity;
 * nothing here writes to a repository, which keeps the evaluator unit-
 * testable with plain inputs.
 *
 * SHEWHART_3SIGMA / STATIC_LIMITS:
 *   observed > UCL                          → ABOVE_UCL (CRITICAL)
 *   observed < LCL                          → BELOW_LCL (CRITICAL)
 *
 * NELSON_RUN8:
 *   Eight consecutive points above (or below) target_value
 *   → RUN_ABOVE_TARGET / RUN_BELOW_TARGET (WARNING)
 *   Falls back to STATIC_LIMITS on the current point too.
 *
 * CUSUM:
 *   Running sum of (observed − target) either side exceeding
 *   4 × window_std deviations → CUSUM_DRIFT (WARNING). The caller is
 *   expected to pass the per-point drift already (computeCusum). This
 *   evaluator just checks the threshold.
 */
public final class OotEvaluator {

    private OotEvaluator() {}

    /** Null when no signal fires. */
    public static OotSignal evaluate(OotRule rule, BigDecimal observed, List<BigDecimal> recentHistory,
                                     BigDecimal cumulativeCusum) {
        if (rule == null || observed == null || !rule.isEnabled()) return null;

        // 1) Static-limit checks always run when UCL/LCL set.
        if (rule.getUcl() != null && observed.compareTo(rule.getUcl()) > 0) {
            return baseSignal(rule, observed, OotSignal.SignalKind.ABOVE_UCL, OotSignal.Severity.CRITICAL);
        }
        if (rule.getLcl() != null && observed.compareTo(rule.getLcl()) < 0) {
            return baseSignal(rule, observed, OotSignal.SignalKind.BELOW_LCL, OotSignal.Severity.CRITICAL);
        }

        // 2) Nelson run-of-8.
        if (rule.getRuleKind() == OotRule.RuleKind.NELSON_RUN8
                && rule.getTargetValue() != null
                && recentHistory != null && recentHistory.size() >= 7) {
            BigDecimal target = rule.getTargetValue();
            // Current point + last 7 → 8 in total.
            int sameSide = 1;   // count the current point itself
            boolean above = observed.compareTo(target) > 0;
            for (int i = recentHistory.size() - 1; i >= 0 && sameSide < 8; i--) {
                BigDecimal v = recentHistory.get(i);
                if ((above && v.compareTo(target) > 0) || (!above && v.compareTo(target) < 0)) sameSide++;
                else break;
            }
            if (sameSide >= 8) {
                return baseSignal(rule, observed,
                        above ? OotSignal.SignalKind.RUN_ABOVE_TARGET : OotSignal.SignalKind.RUN_BELOW_TARGET,
                        OotSignal.Severity.WARNING);
            }
        }

        // 3) CUSUM drift: fires when |cumulative| crosses a 4-sigma band proxied by 4 × target.
        if (rule.getRuleKind() == OotRule.RuleKind.CUSUM
                && cumulativeCusum != null
                && rule.getTargetValue() != null
                && cumulativeCusum.abs().compareTo(rule.getTargetValue().multiply(BigDecimal.valueOf(4))) > 0) {
            return baseSignal(rule, observed, OotSignal.SignalKind.CUSUM_DRIFT, OotSignal.Severity.WARNING);
        }

        return null;
    }

    private static OotSignal baseSignal(OotRule r, BigDecimal observed,
                                        OotSignal.SignalKind kind, OotSignal.Severity sev) {
        LocalDateTime now = ZoneIds.nowApp();
        return OotSignal.builder()
                .ruleId(r.getId())
                .productName(r.getProductName())
                .testName(r.getTestName())
                .observedValue(observed)
                .observedAt(now)
                .signalKind(kind)
                .severity(sev)
                .build();
    }
}
