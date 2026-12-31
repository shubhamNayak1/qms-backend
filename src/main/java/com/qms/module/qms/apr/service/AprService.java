package com.qms.module.qms.apr.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.apr.entity.Apr;
import com.qms.module.qms.apr.repository.AprRepository;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.complaint.repository.MarketComplaintRepository;
import com.qms.module.qms.oos.repository.OosRepository;
import com.qms.module.qms.oot.repository.OotSignalRepository;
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
    private final CapaRepository             capaRepo;
    private final MarketComplaintRepository  complaintRepo;
    private final OosRepository              oosRepo;
    private final OotSignalRepository        ootSignalRepo;
    private final OrgSecurityService         orgSecurity;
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

    @Transactional
    public Apr create(Apr req) {
        if (req.getProductName() == null || req.getPeriodFrom() == null || req.getPeriodTo() == null) {
            throw AppException.badRequest("productName, periodFrom and periodTo are required.");
        }
        if (req.getPeriodTo().isBefore(req.getPeriodFrom())) {
            throw AppException.badRequest("periodTo must be on or after periodFrom.");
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
    @Transactional
    public Apr generate(Long id) {
        Apr row = get(id);
        if (row.getStatus() != Apr.Status.DRAFT && row.getStatus() != Apr.Status.GENERATED) {
            throw AppException.badRequest("Can only (re)generate from DRAFT or GENERATED (now " + row.getStatus() + ").");
        }
        Map<String, Object> counts = aggregate(row.getProductName(), row.getPeriodFrom(), row.getPeriodTo());
        try { row.setCountsJson(mapper.writeValueAsString(counts)); }
        catch (JsonProcessingException e) { throw AppException.badRequest("counts JSON encode failed: " + e.getMessage()); }
        row.setStatus(Apr.Status.GENERATED);
        row.setGeneratedAt(ZoneIds.nowApp());
        return aprRepo.save(row);
    }

    @Transactional
    public Apr submitForReview(Long id) {
        Apr row = get(id);
        if (row.getStatus() != Apr.Status.GENERATED) {
            throw AppException.badRequest("APR must be GENERATED before UNDER_REVIEW (now " + row.getStatus() + ").");
        }
        row.setStatus(Apr.Status.UNDER_REVIEW);
        return aprRepo.save(row);
    }

    @Transactional
    public Apr approve(Long id, String decision, String comment) {
        Apr row = get(id);
        if (row.getStatus() != Apr.Status.UNDER_REVIEW) {
            throw AppException.badRequest("APR must be UNDER_REVIEW to decide (now " + row.getStatus() + ").");
        }
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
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

    private Map<String, Object> aggregate(String product, LocalDate from, LocalDate to) {
        Map<String, Object> out = new TreeMap<>();

        long capaCount = capaRepo.findAll().stream()
                .filter(c -> !Boolean.TRUE.equals(c.getIsDeleted()))
                .filter(c -> product.equalsIgnoreCase(c.getProductName()))
                .filter(c -> inWindow(c.getCreatedAt(), from, to))
                .count();
        out.put("capa", capaCount);

        long complaintCount = complaintRepo.findAll().stream()
                .filter(c -> !Boolean.TRUE.equals(c.getIsDeleted()))
                .filter(c -> product.equalsIgnoreCase(c.getProductName()))
                .filter(c -> inWindow(c.getCreatedAt(), from, to))
                .count();
        out.put("marketComplaints", complaintCount);

        long oosCount = oosRepo.findAll().stream()
                .filter(o -> !Boolean.TRUE.equals(o.getIsDeleted()))
                .filter(o -> product.equalsIgnoreCase(o.getProductName()))
                .filter(o -> o.getRaisedDate() != null && !o.getRaisedDate().isBefore(from) && !o.getRaisedDate().isAfter(to))
                .count();
        out.put("oos", oosCount);

        long ootSignalCount = ootSignalRepo.findAll().stream()
                .filter(s -> !Boolean.TRUE.equals(s.getIsDeleted()))
                .filter(s -> product.equalsIgnoreCase(s.getProductName()))
                .filter(s -> {
                    LocalDate d = s.getObservedAt() == null ? null : s.getObservedAt().toLocalDate();
                    return d != null && !d.isBefore(from) && !d.isAfter(to);
                })
                .count();
        out.put("ootSignals", ootSignalCount);

        out.put("notes", "Deviation / Incident / CC are not yet product-indexed — "
                + "their contribution to APR lands when those entities gain a product_name column.");
        out.put("windowFrom", Objects.toString(from, null));
        out.put("windowTo",   Objects.toString(to,   null));
        out.put("product",    product);
        return out;
    }

    private static boolean inWindow(LocalDateTime ts, LocalDate from, LocalDate to) {
        if (ts == null) return false;
        LocalDate d = ts.toLocalDate();
        return !d.isBefore(from) && !d.isAfter(to);
    }

    private String nextAprNumber(LocalDate today) {
        String prefix = "APR-" + RN_FMT.format(today) + "-";
        numbers.oneAtATime("apr");
        long seq = aprRepo.countByAprNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }
}
