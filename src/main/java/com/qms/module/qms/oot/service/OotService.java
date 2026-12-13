package com.qms.module.qms.oot.service;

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

    // ── Rule CRUD ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<OotRule> listRules() {
        return ruleRepo.findAllByIsDeletedFalseOrderByProductNameAscTestNameAsc();
    }

    @Transactional
    public OotRule saveRule(OotRule req) {
        OotRule row = req.getId() == null ? new OotRule()
                : ruleRepo.findById(req.getId())
                        .orElseThrow(() -> AppException.notFound("OotRule", req.getId()));
        row.setProductName(req.getProductName());
        row.setTestName(req.getTestName());
        row.setUcl(req.getUcl());
        row.setLcl(req.getLcl());
        row.setTargetValue(req.getTargetValue());
        row.setWindowDays(req.getWindowDays() == null ? 90 : req.getWindowDays());
        row.setRuleKind(req.getRuleKind() == null ? OotRule.RuleKind.SHEWHART_3SIGMA : req.getRuleKind());
        row.setEnabled(req.isEnabled());
        row.setNotes(req.getNotes());
        return ruleRepo.save(row);
    }

    @Transactional
    public void deleteRule(Long id) {
        OotRule r = ruleRepo.findById(id).orElseThrow(() -> AppException.notFound("OotRule", id));
        r.setIsDeleted(true);
        ruleRepo.save(r);
    }

    // ── Signal ingest ─────────────────────────────────────────

    /** Entry point for LIMS / test-result handlers. Returns the signal if fired, else null. */
    @Transactional
    public OotSignal ingest(String productName, String testName, String batchNumber,
                            BigDecimal observed, List<BigDecimal> recentHistory,
                            BigDecimal cumulativeCusum) {
        var rule = ruleRepo.findByProductNameAndTestNameAndIsDeletedFalse(productName, testName).orElse(null);
        if (rule == null) return null;    // no rule configured — silent no-op

        OotSignal signal = OotEvaluator.evaluate(rule, observed, recentHistory, cumulativeCusum);
        if (signal == null) return null;

        signal.setBatchNumber(batchNumber);
        signal.setObservedAt(signal.getObservedAt() == null ? ZoneIds.nowApp() : signal.getObservedAt());
        OotSignal saved = signalRepo.save(signal);
        log.info("OOT signal fired: rule {} / {} = {} → {} ({})",
                rule.getProductName(), rule.getTestName(), observed, saved.getSignalKind(), saved.getSeverity());
        return saved;
    }

    // ── Signal admin ──────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<OotSignal> listSignals(Long ruleId, boolean unackOnly) {
        if (ruleId != null) return signalRepo.findAllByRuleIdAndIsDeletedFalseOrderByObservedAtDesc(ruleId);
        if (unackOnly)      return signalRepo.findAllByAcknowledgedAtIsNullAndIsDeletedFalseOrderByObservedAtDesc();
        return signalRepo.findAllByIsDeletedFalseOrderByObservedAtDesc();
    }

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
        s.setAcknowledgedAt(ZoneIds.nowApp());
        s.setAcknowledgedBy(me.getId());
        s.setNarrative(narrative);
        if (linkedOosId       != null) s.setLinkedOosId(linkedOosId);
        if (linkedDeviationId != null) s.setLinkedDeviationId(linkedDeviationId);
        if (linkedCapaId      != null) s.setLinkedCapaId(linkedCapaId);
        return signalRepo.save(s);
    }
}
