package com.qms.module.qms.oot.service;

import com.qms.common.util.ZoneIds;
import com.qms.module.qms.oot.entity.OotRule;
import com.qms.module.qms.oot.entity.OotSignal;
import com.qms.module.qms.oot.entity.OotSignal.Severity;
import com.qms.module.qms.oot.entity.OotSignal.SignalKind;

import java.math.BigDecimal;
import java.util.List;

/**
 * Decides whether a test result is out of trend. No database access, so it can be tested with plain numbers.
 *
 * Limits        above the upper or below the lower limit. Rule "3 sigma" without limits takes
 *               mean +/- 3 standard deviations of the earlier results, once there are ten.
 * Run of seven  seven results in a row on the same side of the target (the site's rule).
 * CUSUM         the summed drift away from the target (or the mean) passes five standard deviations,
 *               with half a standard deviation of slack per result; from ten earlier results on.
 */
public final class OotEvaluator {

    static final int ENOUGH = 10;

    private OotEvaluator() {}

    /** Null when the result fits the trend. {@code before}: earlier results, oldest first. */
    public static OotSignal evaluate(OotRule rule, BigDecimal observed, List<BigDecimal> before) {
        if (rule == null || observed == null || !rule.isEnabled()) return null;
        double x = observed.doubleValue();
        double[] old = before == null ? new double[0] : before.stream().mapToDouble(BigDecimal::doubleValue).toArray();
        double mean = java.util.Arrays.stream(old).average().orElse(0);
        double sd = old.length < ENOUGH ? 0
                : Math.sqrt(java.util.Arrays.stream(old).map(v -> (v - mean) * (v - mean)).sum() / (old.length - 1));

        Double ucl = rule.getUcl() == null ? null : rule.getUcl().doubleValue();
        Double lcl = rule.getLcl() == null ? null : rule.getLcl().doubleValue();
        if (rule.getRuleKind() == OotRule.RuleKind.SHEWHART_3SIGMA && ucl == null && lcl == null && sd > 0) {
            ucl = mean + 3 * sd;
            lcl = mean - 3 * sd;
        }
        if (ucl != null && x > ucl) return signal(rule, observed, SignalKind.ABOVE_UCL, Severity.CRITICAL);
        if (lcl != null && x < lcl) return signal(rule, observed, SignalKind.BELOW_LCL, Severity.CRITICAL);

        if (rule.getRuleKind() == OotRule.RuleKind.NELSON_RUN8 && rule.getTargetValue() != null && old.length >= 6) {
            double target = rule.getTargetValue().doubleValue();
            double side = Math.signum(x - target);
            boolean run = side != 0;
            for (int i = old.length - 6; run && i < old.length; i++) run = Math.signum(old[i] - target) == side;
            if (run) return signal(rule, observed, side > 0 ? SignalKind.RUN_ABOVE_TARGET : SignalKind.RUN_BELOW_TARGET, Severity.WARNING);
        }
        if (rule.getRuleKind() == OotRule.RuleKind.CUSUM && sd > 0) {
            double target = rule.getTargetValue() == null ? mean : rule.getTargetValue().doubleValue();
            double up = 0, down = 0;
            for (int i = 0; i <= old.length; i++) {
                double v = i < old.length ? old[i] : x;
                up = Math.max(0, up + v - target - sd / 2);
                down = Math.max(0, down + target - v - sd / 2);
            }
            if (Math.max(up, down) > 5 * sd) return signal(rule, observed, SignalKind.CUSUM_DRIFT, Severity.WARNING);
        }
        return null;
    }

    private static OotSignal signal(OotRule r, BigDecimal observed, SignalKind kind, Severity severity) {
        return OotSignal.builder().ruleId(r.getId()).productName(r.getProductName()).testName(r.getTestName())
                .observedValue(observed).observedAt(ZoneIds.nowApp()).signalKind(kind).severity(severity).build();
    }
}
