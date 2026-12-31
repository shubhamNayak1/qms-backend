package com.qms.module.qms.recall.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.qms.register.RegisterAccess;
import static com.qms.module.qms.register.RegisterAccess.required;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.recall.entity.Recall;
import com.qms.module.qms.recall.entity.RecallBatch;
import com.qms.module.qms.recall.entity.RecallNotice;
import com.qms.module.qms.recall.repository.RecallBatchRepository;
import com.qms.module.qms.recall.repository.RecallNoticeRepository;
import com.qms.module.qms.recall.repository.RecallRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Phase 3 Block #5 — Recall service.
 *
 * Workflow:
 *   DRAFT ─initiate─▶ INITIATED (stamps initiated_at + actor)
 *                        │
 *                     activity (batches + notices add here)
 *                        │
 *                     progress
 *                        │
 *                  IN_PROGRESS ─complete─▶ COMPLETED
 *                        └─terminate─────▶ TERMINATED
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecallService {

    private static final DateTimeFormatter RN_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    private final com.qms.module.qms.common.service.RecordNumberGenerator numbers;
    private final RecallRepository       recallRepo;
    private final RecallBatchRepository  batchRepo;
    private final RecallNoticeRepository noticeRepo;
    private final OrgSecurityService     orgSecurity;
    private final RegisterAccess         registers;

    // ── Header ──

    @Transactional(readOnly = true)
    public List<Recall> list() {
        return recallRepo.findAllByIsDeletedFalseOrderByIdDesc();
    }

    @Transactional(readOnly = true)
    public Recall get(Long id) {
        return recallRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Recall", id));
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS, entityType = "Recall", description = "Recall saved")
    @Transactional
    public Recall create(Recall req) {
        required(req.getProductName(), "Product");
        required(req.getReason(), "Reason");
        if (req.getId() != null) {
            Recall draft = get(req.getId());
            if (draft.getStatus() != Recall.Status.DRAFT) throw AppException.badRequest("Only a draft can be edited.");
            registers.before(draft);
            draft.setProductName(req.getProductName());
            draft.setReason(req.getReason());
            if (req.getRecallClass() != null) draft.setRecallClass(req.getRecallClass());
            if (req.getScope() != null) draft.setScope(req.getScope());
            return recallRepo.save(draft);
        }
        Recall row = Recall.builder()
                .recallNumber(nextRecallNumber(LocalDate.now(ZoneIds.app())))
                .productName(req.getProductName())
                .recallClass(req.getRecallClass() == null ? Recall.RecallClass.II : req.getRecallClass())
                .reason(req.getReason())
                .scope(req.getScope() == null ? Recall.Scope.DOMESTIC : req.getScope())
                .status(Recall.Status.DRAFT)
                .sourceRecordType(req.getSourceRecordType())
                .sourceRecordId(req.getSourceRecordId())
                .build();
        return recallRepo.save(row);
    }

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.QMS, entityType = "Recall", description = "Recall started", entityIdArgIndex = 0)
    @Transactional
    public Recall initiate(Long id) {
        Recall row = get(id);
        if (row.getStatus() != Recall.Status.DRAFT) {
            throw AppException.badRequest("Recall can only initiate from DRAFT (now " + row.getStatus() + ").");
        }
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        if (batches(id).isEmpty()) throw AppException.badRequest("Add the batches first.");
        registers.before(row);
        row.setStatus(Recall.Status.INITIATED);
        row.setInitiatedAt(ZoneIds.nowApp());
        row.setInitiatedById(me.getId());
        row.setInitiatedByName(me.getFullName());
        return recallRepo.save(row);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Recall", description = "Recall in progress", entityIdArgIndex = 0)
    @Transactional
    public Recall progress(Long id) {
        Recall row = get(id);
        if (row.getStatus() != Recall.Status.INITIATED) {
            throw AppException.badRequest("Only INITIATED can go IN_PROGRESS (now " + row.getStatus() + ").");
        }
        if (notices(id).isEmpty()) throw AppException.badRequest("Record at least one notice first: who was told, and when.");
        registers.before(row);
        row.setStatus(Recall.Status.IN_PROGRESS);
        return recallRepo.save(row);
    }

    @Audited(action = AuditAction.CLOSE, module = AuditModule.QMS, entityType = "Recall", description = "Recall completed", entityIdArgIndex = 0)
    @Transactional
    public Recall complete(Long id, String note) {
        Recall row = get(id);
        if (row.getStatus() != Recall.Status.IN_PROGRESS) {
            throw AppException.badRequest("Only IN_PROGRESS can complete (now " + row.getStatus() + ").");
        }
        if (batches(id).stream().anyMatch(b -> b.getQuantityRecovered() == null || b.getDisposition() == null))
            throw AppException.badRequest("Enter the recovered quantity and what happens with it for every batch first.");
        registers.before(row);
        row.setClosingNote(required(note, "Closing summary"));
        row.setStatus(Recall.Status.COMPLETED);
        row.setCompletedAt(ZoneIds.nowApp());
        return recallRepo.save(row);
    }

    @Audited(action = AuditAction.CANCEL, module = AuditModule.QMS, entityType = "Recall", description = "Recall stopped", entityIdArgIndex = 0)
    @Transactional
    public Recall terminate(Long id, String note) {
        Recall row = get(id);
        if (row.getStatus() == Recall.Status.COMPLETED || row.getStatus() == Recall.Status.TERMINATED) {
            throw AppException.badRequest("Already in a terminal state: " + row.getStatus());
        }
        registers.before(row);
        row.setClosingNote(required(note, "Reason"));
        row.setStatus(Recall.Status.TERMINATED);
        row.setCompletedAt(ZoneIds.nowApp());
        return recallRepo.save(row);
    }

    // ── Batches ──

    @Transactional(readOnly = true)
    public List<RecallBatch> batches(Long recallId) {
        return batchRepo.findAllByRecallIdAndIsDeletedFalseOrderByBatchNumberAsc(recallId);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Recall", description = "Recall batch saved", entityIdArgIndex = 0)
    @Transactional
    public RecallBatch saveBatch(Long recallId, RecallBatch req) {
        requireRunning(recallId);
        required(req.getBatchNumber(), "Batch number");
        for (Integer q : new Integer[]{req.getQuantityShipped(), req.getQuantityInMarket(), req.getQuantityRecovered()})
            if (q != null && q < 0) throw AppException.badRequest("Quantities can't be negative.");
        if (req.getQuantityRecovered() != null && req.getQuantityShipped() != null && req.getQuantityRecovered() > req.getQuantityShipped())
            throw AppException.badRequest("More was recovered than shipped. Check the quantities.");
        RecallBatch row = req.getId() == null ? new RecallBatch()
                : batchRepo.findById(req.getId())
                        .filter(b -> b.getRecallId().equals(recallId))
                        .orElseThrow(() -> AppException.notFound("RecallBatch", req.getId()));
        row.setRecallId(recallId);
        row.setBatchNumber(req.getBatchNumber());
        row.setManufacturedOn(req.getManufacturedOn());
        row.setExpiresOn(req.getExpiresOn());
        row.setQuantityShipped(req.getQuantityShipped());
        row.setQuantityInMarket(req.getQuantityInMarket());
        row.setQuantityRecovered(req.getQuantityRecovered());
        row.setDisposition(req.getDisposition());
        row.setNotes(req.getNotes());
        return batchRepo.save(row);
    }

    // ── Notices ──

    @Transactional(readOnly = true)
    public List<RecallNotice> notices(Long recallId) {
        return noticeRepo.findAllByRecallIdAndIsDeletedFalseOrderBySentAtDesc(recallId);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Recall", description = "Recall notice recorded", entityIdArgIndex = 0)
    @Transactional
    public RecallNotice postNotice(Long recallId, RecallNotice req) {
        requireRunning(recallId);
        required(req.getKind(), "Who was told");
        required(req.getSentTo(), "Sent to");
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        LocalDateTime now = ZoneIds.nowApp();
        RecallNotice row = RecallNotice.builder()
                .recallId(recallId)
                .kind(req.getKind())
                .sentTo(req.getSentTo())
                .subject(req.getSubject())
                .body(req.getBody())
                .sentAt(req.getSentAt() == null ? now : req.getSentAt())
                .sentByName(me.getFullName())
                .attachmentRef(req.getAttachmentRef())
                .build();
        return noticeRepo.save(row);
    }

    private void requireRunning(Long id) {
        Recall r = get(id);
        if (r.getStatus() == Recall.Status.COMPLETED || r.getStatus() == Recall.Status.TERMINATED)
            throw AppException.badRequest("This recall is finished and can no longer be changed.");
    }

    private String nextRecallNumber(LocalDate today) {
        String prefix = "REC-" + RN_FMT.format(today) + "-";
        numbers.oneAtATime("recall");
        long seq = recallRepo.countByRecallNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }
}
