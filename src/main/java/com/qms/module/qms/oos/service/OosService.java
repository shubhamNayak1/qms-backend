package com.qms.module.qms.oos.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.qms.register.RegisterAccess;
import static com.qms.module.qms.register.RegisterAccess.required;
import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.oos.dto.OosPhaseAdvanceRequest;
import com.qms.module.qms.oos.dto.OosRequest;
import com.qms.module.qms.oos.dto.OosResponse;
import com.qms.module.qms.oos.entity.Oos;
import com.qms.module.qms.oos.repository.OosRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Phase 3 Block #1 — Out-of-Specification module.
 *
 * Linear phase workflow per TRACKQS 5.19 / FDA OOS guidance:
 *
 *   DRAFT ─create──▶ PENDING_INVESTIGATION (phase = IA_PRELIMINARY)
 *                        │
 *                    advance / outcome
 *                        │
 *                    IA ─▶ IB ─▶ II ─▶ III
 *                        │                 │
 *                        └── outcome set ──┤
 *                                          ▼
 *                                   PENDING_HEAD_QA  (QA closes / rejects)
 *                                          │
 *                                        ┌─┴─┐
 *                                      CLOSED  REJECTED
 *
 * Each advance records the narrative for the phase being left; setting an
 * outcome short-circuits the phase chain and moves straight to
 * PENDING_HEAD_QA regardless of which phase is currently active (an early
 * assignable-cause finding at IA invalidates the result without running
 * through II or III).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OosService {

    private static final DateTimeFormatter RN_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    private final com.qms.module.qms.common.service.RecordNumberGenerator numbers;
    private final OosRepository     repo;
    private final OrgSecurityService orgSecurity;
    private final RegisterAccess     registers;
    private final com.qms.module.qms.register.RegisterCapa capas;

    @Transactional(readOnly = true)
    public List<OosResponse> list() {
        List<Oos> rows = repo.findAll().stream().filter(o -> !Boolean.TRUE.equals(o.getIsDeleted())).toList();
        var numbers = capas.numbers(rows.stream().map(Oos::getLinkedCapaId).toList());
        return rows.stream().map(o -> {
            OosResponse r = OosResponse.from(o);
            r.setLinkedCapaNumber(o.getLinkedCapaId() == null ? null : numbers.get(o.getLinkedCapaId()));
            return r;
        }).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public OosResponse get(Long id) {
        return shown(load(id));
    }

    private OosResponse shown(Oos o) {
        OosResponse r = OosResponse.from(o);
        r.setLinkedCapaNumber(capas.number(o.getLinkedCapaId()));
        return r;
    }

    /** Raises a CAPA for a result that is not declared invalid. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Oos", description = "CAPA raised from this OOS", entityIdArgIndex = 0)
    @Transactional
    public OosResponse raiseCapa(Long id, com.qms.module.qms.register.RegisterCapa.Wish wish) {
        Oos o = load(id);
        if (o.getStatus() == QmsStatus.DRAFT) throw AppException.badRequest("Hand in the OOS first, then raise the CAPA.");
        if (o.getOosOutcome() == Oos.OosOutcome.INVALIDATED) throw AppException.badRequest("The result was found invalid, so it needs no CAPA.");
        registers.before(OosResponse.from(o));
        var capa = capas.raise("OOS", o.getId(), o.getRecordNumber(), o.getLinkedCapaId(), o.getProductName(), o.getBatchNumber(), o.getTitle(),
                "Out-of-specification result " + o.getRecordNumber() + ": " + o.getProductName() + ", batch " + o.getBatchNumber() + ", " + o.getTestName()
                        + ". Specification: " + o.getSpecification() + ". Observed: " + o.getObservedResult() + "."
                        + (o.getOutcomeJustification() == null ? "" : "\n" + o.getOutcomeJustification()), wish, o.getPriority());
        o.setLinkedCapaId(capa.getId());
        return shown(repo.save(o));
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS, entityType = "Oos", description = "OOS raised")
    @Transactional
    public OosResponse create(OosRequest req) {
        check(req);
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        LocalDate today = LocalDate.now(ZoneIds.app());

        Oos o = Oos.builder()
                .recordNumber(nextRecordNumber(today))
                .title(nonBlank(req.getTitle(), "OOS: " + req.getProductName() + " / " + req.getBatchNumber()))
                .description(req.getDescription())
                .status(QmsStatus.DRAFT)
                .priority(req.getPriority() == null ? Priority.MEDIUM : req.getPriority())
                .productName(req.getProductName())
                .batchNumber(req.getBatchNumber())
                .testName(req.getTestName())
                .testMethod(req.getTestMethod())
                .specification(req.getSpecification())
                .observedResult(req.getObservedResult())
                .sampleReference(req.getSampleReference())
                .analystId(req.getAnalystId())
                .analystName(req.getAnalystName())
                .limsReference(req.getLimsReference())
                .departmentId(req.getDepartmentId())
                .departmentName(req.getDepartmentName())
                .raisedById(me.getId())
                .raisedByName(me.getFullName())
                .raisedDate(today)
                .dueDate(req.getDueDate())
                .oosPhase(Oos.OosPhase.IA_PRELIMINARY)
                .build();
        return OosResponse.from(repo.save(o));
    }

    private static void check(OosRequest req) {
        required(req.getProductName(), "Product");
        required(req.getBatchNumber(), "Batch number");
        required(req.getTestName(), "Test");
        required(req.getSpecification(), "Specification");
        required(req.getObservedResult(), "Observed result");
    }

    /** Corrections before it is handed in. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Oos", description = "OOS draft changed", entityIdArgIndex = 0)
    @Transactional
    public OosResponse update(Long id, OosRequest req) {
        Oos o = load(id);
        if (o.getStatus() != QmsStatus.DRAFT) throw AppException.badRequest("Only a draft can be edited.");
        check(req);
        registers.before(OosResponse.from(o));
        o.setTitle(nonBlank(req.getTitle(), "OOS: " + req.getProductName() + " / " + req.getBatchNumber()));
        o.setDescription(req.getDescription());
        if (req.getPriority() != null) o.setPriority(req.getPriority());
        o.setProductName(req.getProductName());
        o.setBatchNumber(req.getBatchNumber());
        o.setTestName(req.getTestName());
        o.setTestMethod(req.getTestMethod());
        o.setSpecification(req.getSpecification());
        o.setObservedResult(req.getObservedResult());
        o.setSampleReference(req.getSampleReference());
        o.setAnalystName(req.getAnalystName());
        o.setLimsReference(req.getLimsReference());
        o.setDueDate(req.getDueDate());
        return OosResponse.from(repo.save(o));
    }

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.QMS, entityType = "Oos", description = "OOS handed in", entityIdArgIndex = 0)
    @Transactional
    public OosResponse submit(Long id) {
        Oos o = load(id);
        if (o.getStatus() != QmsStatus.DRAFT) {
            throw AppException.badRequest("Only a DRAFT OOS can be submitted; current status: " + o.getStatus());
        }
        o.setStatus(QmsStatus.PENDING_INVESTIGATION);
        return OosResponse.from(repo.save(o));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Oos", description = "OOS investigation phase recorded", entityIdArgIndex = 0)
    @Transactional
    public OosResponse advancePhase(Long id, OosPhaseAdvanceRequest req) {
        Oos o = load(id);
        if (o.getStatus() != QmsStatus.PENDING_INVESTIGATION) {
            throw AppException.badRequest(
                    "Phase advance only allowed while status = PENDING_INVESTIGATION (now " + o.getStatus() + ").");
        }
        required(req.getNarrative(), "What was done and found");
        registers.before(OosResponse.from(o));
        // Stamp the narrative onto the CURRENT phase.
        switch (o.getOosPhase()) {
            case IA_PRELIMINARY       -> o.setPhaseIaNarrative(req.getNarrative());
            case IB_LAB_INVESTIGATION -> o.setPhaseIbNarrative(req.getNarrative());
            case II_FULL_INVESTIGATION -> o.setPhaseIiNarrative(req.getNarrative());
            case III_RETESTING        -> o.setPhaseIiiNarrative(req.getNarrative());
        }

        if (req.getOutcome() != null && !req.getOutcome().isBlank()) {
            // Outcome set → short-circuit to PENDING_HEAD_QA regardless of phase
            Oos.OosOutcome outcome;
            try { outcome = Oos.OosOutcome.valueOf(req.getOutcome()); }
            catch (IllegalArgumentException e) {
                throw AppException.badRequest("Unknown oosOutcome: " + req.getOutcome());
            }
            required(req.getOutcomeJustification(), "Reason for the outcome");
            o.setOosOutcome(outcome);
            o.setOutcomeJustification(req.getOutcomeJustification());
            if (outcome == Oos.OosOutcome.CONFIRMED_OOS) {
                if (req.getLinkedCapaId() != null) {
                    capas.requireLive(req.getLinkedCapaId());
                    o.setLinkedCapaId(req.getLinkedCapaId());
                }
            }
            o.setStatus(QmsStatus.PENDING_HEAD_QA);
            return OosResponse.from(repo.save(o));
        }

        // No outcome → walk to the next phase; refuse to advance past III.
        Oos.OosPhase next = switch (o.getOosPhase()) {
            case IA_PRELIMINARY       -> Oos.OosPhase.IB_LAB_INVESTIGATION;
            case IB_LAB_INVESTIGATION -> Oos.OosPhase.II_FULL_INVESTIGATION;
            case II_FULL_INVESTIGATION -> Oos.OosPhase.III_RETESTING;
            case III_RETESTING        -> throw AppException.badRequest(
                    "Already at Phase III — set an outcome to close the investigation.");
        };
        o.setOosPhase(next);
        return OosResponse.from(repo.save(o));
    }

    @Audited(action = AuditAction.CLOSE, module = AuditModule.QMS, entityType = "Oos", description = "OOS closed", entityIdArgIndex = 0)
    @Transactional
    public OosResponse close(Long id, String comment) {
        Oos o = load(id);
        if (o.getStatus() != QmsStatus.PENDING_HEAD_QA) {
            throw AppException.badRequest(
                    "OOS must be at PENDING_HEAD_QA to close (now " + o.getStatus() + ").");
        }
        if (o.getOosOutcome() == null) {
            throw AppException.badRequest("Cannot close without an oosOutcome set.");
        }
        registers.requireSomeoneElse(o.getRaisedById(), "OOS");
        registers.before(OosResponse.from(o));
        o.setStatus(QmsStatus.CLOSED);
        o.setClosedAt(ZoneIds.nowApp());
        if (comment != null && !comment.isBlank()) {
            o.setDescription((o.getDescription() == null ? "" : o.getDescription() + "\n\n")
                    + "[QA close] " + comment);
        }
        return OosResponse.from(repo.save(o));
    }

    @Audited(action = AuditAction.REJECT, module = AuditModule.QMS, entityType = "Oos", description = "OOS sent back", entityIdArgIndex = 0)
    @Transactional
    public OosResponse reject(Long id, String comment) {
        Oos o = load(id);
        if (o.getStatus() != QmsStatus.PENDING_HEAD_QA) {
            throw AppException.badRequest(
                    "OOS must be at PENDING_HEAD_QA to reject (now " + o.getStatus() + ").");
        }
        required(comment, "Reason");
        registers.requireSomeoneElse(o.getRaisedById(), "OOS");
        registers.before(OosResponse.from(o));
        // Back to the same phase; the outcome has to be found again.
        o.setStatus(QmsStatus.PENDING_INVESTIGATION);
        o.setOosOutcome(null);
        o.setOutcomeJustification(null);
        o.setDescription((o.getDescription() == null ? "" : o.getDescription() + "\n\n") + "[Sent back by QA] " + comment.trim());
        return OosResponse.from(repo.save(o));
    }

    // ── Helpers ───────────────────────────────────────────────

    private Oos load(Long id) {
        return repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("OOS", id));
    }

    private String nextRecordNumber(LocalDate today) {
        String prefix = "OOS-" + RN_FMT.format(today) + "-";
        numbers.oneAtATime("oos");
        long seq = repo.countByRecordNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }

    private static String nonBlank(String v, String fallback) {
        return v == null || v.isBlank() ? fallback : v;
    }
}
