package com.qms.module.qms.oot.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.qms.register.RegisterAccess;
import static com.qms.module.qms.register.RegisterAccess.required;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.oot.entity.OotRule;
import com.qms.module.qms.oot.entity.OotSignal;
import com.qms.module.qms.oot.repository.OotRuleRepository;
import com.qms.module.qms.oot.repository.OotSignalRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Phase 3 Block #2 — OOT rule + signal store.
 *
 * ingest(productName, testName, batch, observed, recentHistory, cusum)
 * is the entry point: looks up the matching rule, runs OotEvaluator, and
 * persists a signal if one fires. LIMS integrations call this; the
 * cross-module link to OOS / Deviation / CAPA happens separately when
 * an operator acknowledges the signal.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OotService {

    private final OotRuleRepository   ruleRepo;
    private final OotSignalRepository signalRepo;
    private final OrgSecurityService  orgSecurity;
    private final RegisterAccess      registers;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final com.qms.module.qms.register.RegisterCapa capas;

    // ── Rule CRUD ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<OotRule> listRules() {
        return ruleRepo.findAllByIsDeletedFalseOrderByProductNameAscTestNameAsc();
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "OotRule", description = "Trend limits saved")
    @Transactional
    public OotRule saveRule(OotRule req) {
        OotRule row = req.getId() == null ? new OotRule()
                : ruleRepo.findById(req.getId())
                        .orElseThrow(() -> AppException.notFound("OotRule", req.getId()));
        if (req.getId() != null) registers.before(row);
        String product = required(req.getProductName(), "Product"), test = required(req.getTestName(), "Test");
        ruleRepo.findByProductNameAndTestNameAndIsDeletedFalse(product, test)
                .filter(r -> !r.getId().equals(req.getId()))
                .ifPresent(r -> { throw AppException.conflict("There are already limits for this product and test."); });
        if (req.getUcl() != null && req.getLcl() != null && req.getUcl().compareTo(req.getLcl()) <= 0)
            throw AppException.badRequest("The upper limit must be above the lower limit.");
        if (req.getRuleKind() == OotRule.RuleKind.STATIC_LIMITS && req.getUcl() == null && req.getLcl() == null)
            throw AppException.badRequest("Fixed limits need an upper or a lower limit.");
        if (req.getRuleKind() == OotRule.RuleKind.NELSON_RUN8 && req.getTargetValue() == null)
            throw AppException.badRequest("Runs on one side need a target value.");
        row.setProductName(product);
        row.setTestName(test);
        row.setUcl(req.getUcl());
        row.setLcl(req.getLcl());
        row.setTargetValue(req.getTargetValue());
        row.setWindowDays(req.getWindowDays() == null ? 90 : req.getWindowDays());
        row.setRuleKind(req.getRuleKind() == null ? OotRule.RuleKind.SHEWHART_3SIGMA : req.getRuleKind());
        row.setEnabled(req.isEnabled());
        row.setNotes(req.getNotes());
        return ruleRepo.save(row);
    }

    // ── Signal ingest ─────────────────────────────────────────

    /** From a LIMS, by product and test. */
    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS, entityType = "OotRule", description = "Test result received")
    @Transactional
    public OotSignal ingest(String productName, String testName, String batchNumber, BigDecimal observed) {
        OotRule rule = ruleRepo.findByProductNameAndTestNameAndIsDeletedFalse(
                        required(productName, "Product"), required(testName, "Test"))
                .orElseThrow(() -> AppException.badRequest("No trend limits are set for this product and test."));
        return keep(rule, batchNumber, observed);
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS, entityType = "OotRule", description = "Test result entered", entityIdArgIndex = 0)
    @Transactional
    public OotSignal enter(Long ruleId, String batchNumber, BigDecimal observed) {
        return keep(ruleRepo.findById(ruleId).orElseThrow(() -> AppException.notFound("Trend limit", ruleId)), batchNumber, observed);
    }

    /** Keeps the result and compares it with those before it. Returns the signal, or null. */
    private OotSignal keep(OotRule rule, String batchNumber, BigDecimal observed) {
        required(observed, "Result");
        if (!rule.isEnabled()) throw AppException.badRequest("The trend limits of this test are switched off.");
        com.qms.module.audit.context.AuditContextHolder.set(com.qms.module.audit.context.AuditContext.builder().entityId(rule.getId())
                .description("Test result entered: " + observed.toPlainString() + (batchNumber == null || batchNumber.isBlank() ? "" : ", batch " + batchNumber)).build());
        var now = ZoneIds.nowApp();
        List<BigDecimal> before = jdbc.queryForList("SELECT observed_value FROM qms_oot_result WHERE rule_id = ? AND observed_at >= ? ORDER BY observed_at, id",
                BigDecimal.class, rule.getId(), now.minusDays(rule.getWindowDays()));
        OotSignal signal = OotEvaluator.evaluate(rule, observed, before);
        if (signal != null) {
            signal.setBatchNumber(batchNumber);
            signal = signalRepo.saveAndFlush(signal);
        }
        jdbc.update("INSERT INTO qms_oot_result (rule_id, batch_number, observed_value, observed_at, entered_by_name, signal_id) VALUES (?,?,?,?,?,?)",
                rule.getId(), batchNumber, observed, now, registers.me().getFullName(), signal == null ? null : signal.getId());
        return signal;
    }

    @Transactional(readOnly = true)
    public List<java.util.Map<String, Object>> results(Long ruleId) {
        return jdbc.query("SELECT * FROM (SELECT * FROM qms_oot_result WHERE rule_id = ? ORDER BY observed_at DESC, id DESC LIMIT 100) x ORDER BY observed_at, id",
                (rs, n) -> {
                    java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("batchNumber", rs.getString("batch_number"));
                    m.put("value", rs.getBigDecimal("observed_value").stripTrailingZeros());
                    m.put("observedAt", rs.getTimestamp("observed_at").toLocalDateTime());
                    m.put("enteredBy", rs.getString("entered_by_name"));
                    m.put("signalId", rs.getObject("signal_id"));
                    return m;
                }, ruleId);
    }

    // ── Signal admin ──────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<OotSignal> listSignals(Long ruleId, boolean unackOnly) {
        List<OotSignal> rows = ruleId != null ? signalRepo.findAllByRuleIdAndIsDeletedFalseOrderByObservedAtDesc(ruleId)
                : unackOnly ? signalRepo.findAllByAcknowledgedAtIsNullAndIsDeletedFalseOrderByObservedAtDesc()
                : signalRepo.findAllByIsDeletedFalseOrderByObservedAtDesc();
        var numbers = capas.numbers(rows.stream().map(OotSignal::getLinkedCapaId).toList());
        rows.forEach(s -> s.setLinkedCapaNumber(s.getLinkedCapaId() == null ? null : numbers.get(s.getLinkedCapaId())));
        return rows;
    }

    /** Raises a CAPA for a signal, answered or not. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "OotSignal", description = "CAPA raised from this signal", entityIdArgIndex = 0)
    @Transactional
    public OotSignal raiseCapa(Long signalId, com.qms.module.qms.register.RegisterCapa.Wish wish) {
        OotSignal s = signalRepo.findById(signalId).orElseThrow(() -> AppException.notFound("OotSignal", signalId));
        registers.before(s);
        var capa = capas.raise("OOT", s.getId(), s.getNumber(), s.getLinkedCapaId(), s.getProductName(), s.getBatchNumber(), "Out of trend: " + s.getProductName() + " / " + s.getTestName(),
                "Out-of-trend signal " + s.getNumber() + ": " + s.getProductName() + ", " + s.getTestName()
                        + (s.getBatchNumber() == null || s.getBatchNumber().isBlank() ? "" : ", batch " + s.getBatchNumber())
                        + ". Result: " + s.getObservedValue().stripTrailingZeros().toPlainString() + ". Signal: " + inWords(s.getSignalKind()) + "."
                        + (s.getNarrative() == null ? "" : "\n" + s.getNarrative()), wish,
                s.getSeverity() == OotSignal.Severity.CRITICAL ? com.qms.common.enums.Priority.HIGH : com.qms.common.enums.Priority.MEDIUM);
        s.setLinkedCapaId(capa.getId());
        s.setLinkedCapaNumber(capa.getRecordNumber());
        return signalRepo.save(s);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "OotSignal", description = "Out-of-trend signal answered", entityIdArgIndex = 0)
    @Transactional
    public OotSignal acknowledge(Long signalId, String narrative,
                                 Long linkedOosId, Long linkedDeviationId, Long linkedCapaId) {
        OotSignal s = signalRepo.findById(signalId)
                .orElseThrow(() -> AppException.notFound("OotSignal", signalId));
        if (s.getAcknowledgedAt() != null) {
            throw AppException.badRequest("Signal already acknowledged.");
        }
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        required(narrative, "Answer");
        registers.before(s);
        s.setAcknowledgedByName(me.getFullName());
        s.setAcknowledgedAt(ZoneIds.nowApp());
        s.setAcknowledgedBy(me.getId());
        s.setNarrative(narrative);
        if (linkedOosId       != null) s.setLinkedOosId(linkedOosId);
        if (linkedDeviationId != null) s.setLinkedDeviationId(linkedDeviationId);
        if (linkedCapaId != null) {
            capas.requireLive(linkedCapaId);
            s.setLinkedCapaId(linkedCapaId);
        }
        return signalRepo.save(s);
    }

    private static String inWords(OotSignal.SignalKind k) {
        return switch (k) {
            case ABOVE_UCL        -> "above the upper limit";
            case BELOW_LCL        -> "below the lower limit";
            case RUN_ABOVE_TARGET -> "seven results in a row above the target";
            case RUN_BELOW_TARGET -> "seven results in a row below the target";
            case CUSUM_DRIFT      -> "slow drift";
        };
    }
}
