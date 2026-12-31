package com.qms.module.qms.recall.service;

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

    @Transactional
    public Recall create(Recall req) {
        if (req.getProductName() == null || req.getReason() == null) {
            throw AppException.badRequest("productName and reason are required.");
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

    @Transactional
    public Recall initiate(Long id) {
        Recall row = get(id);
        if (row.getStatus() != Recall.Status.DRAFT) {
            throw AppException.badRequest("Recall can only initiate from DRAFT (now " + row.getStatus() + ").");
        }
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        row.setStatus(Recall.Status.INITIATED);
        row.setInitiatedAt(ZoneIds.nowApp());
        row.setInitiatedById(me.getId());
        row.setInitiatedByName(me.getFullName());
        return recallRepo.save(row);
    }

    @Transactional
    public Recall progress(Long id) {
        Recall row = get(id);
        if (row.getStatus() != Recall.Status.INITIATED) {
            throw AppException.badRequest("Only INITIATED can go IN_PROGRESS (now " + row.getStatus() + ").");
        }
        row.setStatus(Recall.Status.IN_PROGRESS);
        return recallRepo.save(row);
    }

    @Transactional
    public Recall complete(Long id) {
        Recall row = get(id);
        if (row.getStatus() != Recall.Status.IN_PROGRESS) {
            throw AppException.badRequest("Only IN_PROGRESS can complete (now " + row.getStatus() + ").");
        }
        row.setStatus(Recall.Status.COMPLETED);
        row.setCompletedAt(ZoneIds.nowApp());
        return recallRepo.save(row);
    }

    @Transactional
    public Recall terminate(Long id) {
        Recall row = get(id);
        if (row.getStatus() == Recall.Status.COMPLETED || row.getStatus() == Recall.Status.TERMINATED) {
            throw AppException.badRequest("Already in a terminal state: " + row.getStatus());
        }
        row.setStatus(Recall.Status.TERMINATED);
        row.setCompletedAt(ZoneIds.nowApp());
        return recallRepo.save(row);
    }

    // ── Batches ──

    @Transactional(readOnly = true)
    public List<RecallBatch> batches(Long recallId) {
        return batchRepo.findAllByRecallIdAndIsDeletedFalseOrderByBatchNumberAsc(recallId);
    }

    @Transactional
    public RecallBatch saveBatch(Long recallId, RecallBatch req) {
        get(recallId);
        RecallBatch row = req.getId() == null ? new RecallBatch()
                : batchRepo.findById(req.getId())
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

    @Transactional
    public RecallNotice postNotice(Long recallId, RecallNotice req) {
        get(recallId);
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

    private String nextRecallNumber(LocalDate today) {
        String prefix = "REC-" + RN_FMT.format(today) + "-";
        numbers.oneAtATime("recall");
        long seq = recallRepo.countByRecallNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }
}
