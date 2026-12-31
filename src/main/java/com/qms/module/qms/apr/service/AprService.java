package com.qms.module.qms.apr.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.qms.register.RegisterAccess;
import static com.qms.module.qms.register.RegisterAccess.required;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.apr.entity.Apr;
import com.qms.module.qms.apr.repository.AprRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Phase 3 Block #4 — Annual Product Review service.
 *
 * generate() aggregates counts for the (product, period) window across
 * CAPA, Market Complaint, OOS, and OOT and stamps them into counts_json
 * so later reads are O(1). The authoritative data stays in the source
 * modules — this is a rollup, not a copy.
 *
 * Deviation, Incident, and Change Control do not currently carry a
 * product_name column; adding one is the Phase-3 Block #4 follow-up
 * before APR truly covers every module. For now the rollup carries
 * what is readily available and flags the gap in the narrative.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AprService {

    private static final DateTimeFormatter RN_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    private final com.qms.module.qms.common.service.RecordNumberGenerator numbers;
    private final AprRepository              aprRepo;
    private final OrgSecurityService         orgSecurity;
    private final RegisterAccess             registers;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final ObjectMapper               mapper;

    @Transactional(readOnly = true)
    public List<Apr> list(String product) {
        return product == null
                ? aprRepo.findAllByIsDeletedFalseOrderByPeriodToDesc()
                : aprRepo.findAllByProductNameAndIsDeletedFalseOrderByPeriodToDesc(product);
    }

    @Transactional(readOnly = true)
    public Apr get(Long id) {
        return aprRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("APR", id));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Apr", description = "Product review saved")
    @Transactional
    public Apr create(Apr req) {
        if (req.getProductName() == null || req.getPeriodFrom() == null || req.getPeriodTo() == null) {
            throw AppException.badRequest("Product and both dates are required.");
        }
        if (req.getPeriodTo().isBefore(req.getPeriodFrom())) {
            throw AppException.badRequest("The end must not be before the start.");
        }
        if (req.getId() != null) {
            Apr row = get(req.getId());
            if (row.getStatus() != Apr.Status.DRAFT && row.getStatus() != Apr.Status.GENERATED && row.getStatus() != Apr.Status.REJECTED)
                throw AppException.badRequest("This review is with QA or finished, so it can't be edited.");
            registers.before(row);
            boolean moved = !row.getPeriodFrom().equals(req.getPeriodFrom()) || !row.getPeriodTo().equals(req.getPeriodTo())
                    || !row.getProductName().equals(req.getProductName());
            row.setProductName(req.getProductName());
            row.setPeriodFrom(req.getPeriodFrom());
            row.setPeriodTo(req.getPeriodTo());
            row.setNarrative(req.getNarrative());
            if (moved) { row.setCountsJson(null); row.setStatus(Apr.Status.DRAFT); }   // collected for another period
            return aprRepo.save(row);
        }
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        Apr row = Apr.builder()
                .aprNumber(nextAprNumber(LocalDate.now(ZoneIds.app())))
                .productName(req.getProductName())
                .periodFrom(req.getPeriodFrom())
                .periodTo(req.getPeriodTo())
                .status(Apr.Status.DRAFT)
                .narrative(req.getNarrative())
                .raisedById(me.getId())
                .raisedByName(me.getFullName())
                .build();
        return aprRepo.save(row);
    }

    /** Builds the counts_json and flips status DRAFT → GENERATED. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Apr", description = "Records of the period collected", entityIdArgIndex = 0)
    @Transactional
    public Apr generate(Long id) {
        Apr row = get(id);
        if (row.getStatus() != Apr.Status.DRAFT && row.getStatus() != Apr.Status.GENERATED && row.getStatus() != Apr.Status.REJECTED) {
            throw AppException.badRequest("Can only (re)generate from DRAFT or GENERATED (now " + row.getStatus() + ").");
        }
        Map<String, Object> counts = aggregate(row.getProductName(), row.getPeriodFrom(), row.getPeriodTo());
        try { row.setCountsJson(mapper.writeValueAsString(counts)); }
        catch (JsonProcessingException e) { throw AppException.badRequest("counts JSON encode failed: " + e.getMessage()); }
        row.setStatus(Apr.Status.GENERATED);
        row.setGeneratedAt(ZoneIds.nowApp());
        return aprRepo.save(row);
    }

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.QMS, entityType = "Apr", description = "Product review handed in", entityIdArgIndex = 0)
    @Transactional
    public Apr submitForReview(Long id) {
        Apr row = get(id);
        if (row.getStatus() != Apr.Status.GENERATED) {
            throw AppException.badRequest("APR must be GENERATED before UNDER_REVIEW (now " + row.getStatus() + ").");
        }
        required(row.getNarrative(), "The assessment text");
        row.setStatus(Apr.Status.UNDER_REVIEW);
        return aprRepo.save(row);
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.QMS, entityType = "Apr", description = "Product review decided", entityIdArgIndex = 0)
    @Transactional
    public Apr approve(Long id, String decision, String comment) {
        Apr row = get(id);
        if (row.getStatus() != Apr.Status.UNDER_REVIEW) {
            throw AppException.badRequest("APR must be UNDER_REVIEW to decide (now " + row.getStatus() + ").");
        }
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        registers.requireSomeoneElse(row.getRaisedById(), "review");
        if ("REJECT".equalsIgnoreCase(decision)) required(comment, "Reason");
        registers.before(row);
        LocalDateTime now = ZoneIds.nowApp();
        row.setApprovedById(me.getId());
        row.setApprovedByName(me.getFullName());
        row.setApprovedAt(now);
        if ("APPROVE".equalsIgnoreCase(decision)) {
            row.setStatus(Apr.Status.APPROVED);
        } else if ("REJECT".equalsIgnoreCase(decision)) {
            row.setStatus(Apr.Status.REJECTED);
        } else {
            throw AppException.badRequest("decision must be APPROVE or REJECT.");
        }
        if (comment != null && !comment.isBlank()) {
            row.setNarrative((row.getNarrative() == null ? "" : row.getNarrative() + "\n\n")
                    + "[QA " + row.getStatus() + "] " + comment);
        }
        return aprRepo.save(row);
    }

    @Audited(action = AuditAction.CLOSE, module = AuditModule.QMS, entityType = "Apr", description = "Product review closed", entityIdArgIndex = 0)
    @Transactional
    public Apr close(Long id) {
        Apr row = get(id);
        if (row.getStatus() != Apr.Status.APPROVED) {
            throw AppException.badRequest("APR must be APPROVED to close (now " + row.getStatus() + ").");
        }
        row.setStatus(Apr.Status.CLOSED);
        row.setClosedAt(ZoneIds.nowApp());
        return aprRepo.save(row);
    }

    // ── Aggregator ────────────────────────────────────────────

    /** The quality records of the product in the period, as a snapshot: later changes don't alter an approved review. */
    private Map<String, Object> aggregate(String product, LocalDate from, LocalDate to) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        String rec = "SELECT id, record_number AS number, title, status FROM %s WHERE is_deleted = FALSE AND %s AND created_at >= ? AND created_at < ? ORDER BY id";
        String is = "LOWER(product_name) = LOWER(?)", has = "POSITION(LOWER(?) IN LOWER(COALESCE(%s, ''))) > 0";
        add(out, "deviations", rec.formatted("qms_deviation", has.formatted("product_batch")), product, from, to);
        add(out, "complaints", rec.formatted("qms_market_complaint", is), product, from, to);
        add(out, "changeControls", rec.formatted("qms_change_control", has.formatted("product_material")), product, from, to);
        add(out, "capas", rec.formatted("qms_capa", is), product, from, to);
        add(out, "oos", rec.formatted("qms_oos", is), product, from, to);
        add(out, "ootSignals", "SELECT id, COALESCE(batch_number, '') AS number, test_name || ': ' || signal_kind AS title, CASE WHEN acknowledged_at IS NULL THEN 'OPEN' ELSE 'ANSWERED' END AS status "
                + "FROM qms_oot_signal WHERE is_deleted = FALSE AND LOWER(product_name) = LOWER(?) AND observed_at >= ? AND observed_at < ? ORDER BY id", product, from, to);
        add(out, "recalls", "SELECT id, recall_number AS number, reason AS title, status FROM qms_recall WHERE is_deleted = FALSE AND LOWER(product_name) = LOWER(?) AND created_at >= ? AND created_at < ? ORDER BY id", product, from, to);
        add(out, "risks", "SELECT id, risk_number AS number, title, risk_level || ', ' || status AS status FROM qms_risk WHERE is_deleted = FALSE AND LOWER(product_name) = LOWER(?) AND created_at >= ? AND created_at < ? ORDER BY id", product, from, to);
        return out;
    }

    private void add(Map<String, Object> out, String key, String sql, String product, LocalDate from, LocalDate to) {
        out.put(key, jdbc.queryForList(sql, product, from.atStartOfDay(), to.plusDays(1).atStartOfDay()));
    }

    private String nextAprNumber(LocalDate today) {
        String prefix = "APR-" + RN_FMT.format(today) + "-";
        numbers.oneAtATime("apr");
        long seq = aprRepo.countByAprNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }
}
