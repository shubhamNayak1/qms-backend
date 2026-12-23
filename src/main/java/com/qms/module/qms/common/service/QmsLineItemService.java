package com.qms.module.qms.common.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.exception.AppException;
import com.qms.common.util.HtmlSanitizer;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.dto.request.QmsLineItemRequest;
import com.qms.module.qms.common.dto.response.QmsLineItemResponse;
import com.qms.module.qms.common.entity.QmsLineItem;
import com.qms.module.qms.common.repository.QmsLineItemRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * CRUD for the "Existing System / Proposed System / Justification" rows
 * that attach to every QMS record. Shared across all 5 sub-modules.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QmsLineItemService {

    private final QmsLineItemRepository    repository;
    private final QmsRecordLookupService   recordLookup;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final com.qms.module.qms.common.workflow.QmsWorkflowEngine workflowEngine;
    private final OrgSecurityService       orgSecurity;
    private final QmsRowVoids              voids;

    // ─────────────────────────────────────────────────────────
    //  Read
    // ─────────────────────────────────────────────────────────

    /** Record screen: every row, voided ones included and marked. */
    public List<QmsLineItemResponse> listForScreen(QmsRecordType recordType, Long recordId) {
        recordLookup.findByTypeAndId(recordType, recordId);  // existence check
        return repository.findAllByRecordTypeAndRecordIdOrderBySrNoAsc(recordType, recordId)
                .stream().map(e -> {
                    QmsLineItemResponse x = toResponse(e);
                    x.setVoided(Boolean.TRUE.equals(e.getIsDeleted()));
                    x.setVoidReason(e.getVoidReason());
                    x.setVoidedBy(e.getVoidedBy());
                    x.setVoidedAt(e.getVoidedAt());
                    return x;
                }).toList();
    }

    /** Live rows only (PDFs and business logic). */
    public List<QmsLineItemResponse> list(QmsRecordType recordType, Long recordId) {
        recordLookup.findByTypeAndId(recordType, recordId);  // existence check
        return repository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderBySrNoAsc(recordType, recordId)
                .stream().map(this::toResponse).toList();
    }

    // ─────────────────────────────────────────────────────────
    //  Create / Update / Delete
    // ─────────────────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS,
             entityType = "QmsLineItem",
             description = "Line item added to QMS record")
    @Transactional
    public QmsLineItemResponse create(QmsRecordType recordType, Long recordId,
                                       QmsLineItemRequest req) {
        requireMayChange(recordType, recordId);

        User actor = orgSecurity.currentUser().orElse(null);

        // Auto-assign Sr No after the highest one on the record. Voided rows
        // stay visible, so counting live rows could repeat a number.
        long existingCount = repository.findAllByRecordTypeAndRecordIdOrderBySrNoAsc(recordType, recordId)
                .stream().mapToLong(i -> i.getSrNo() == null ? 0 : i.getSrNo()).max().orElse(0);

        QmsLineItem item = QmsLineItem.builder()
                .recordType(recordType)
                .recordId(recordId)
                .srNo((int) existingCount + 1)
                .existingSystem(req.getExistingSystem())
                .proposedSystem(req.getProposedSystem())
                .justification(req.getJustification())
                .proposedById(actor != null ? actor.getId() : null)
                .proposedByName(actor != null ? actor.getFullName() : null)
                .proposedDate(req.getProposedDate() != null ? req.getProposedDate() : LocalDate.now())
                .status(req.getStatus())
                .remark(req.getRemark())
                .build();
        QmsLineItem saved = repository.save(item);
        log.info("Line item created on {} #{}", recordType, recordId);
        return toResponse(saved);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS,
             entityType = "QmsLineItem", entityIdArgIndex = 0,
             description = "Line item updated (e.g. verification status)")
    @Transactional
    public QmsLineItemResponse update(Long lineItemId, QmsLineItemRequest req) {
        QmsLineItem item = require(lineItemId);
        requireMayChange(item.getRecordType(), item.getRecordId());
        // R.4 — rich-text line-item narratives are Jsoup-cleaned on save.
        if (req.getExistingSystem() != null) item.setExistingSystem(HtmlSanitizer.sanitize(req.getExistingSystem()));
        if (req.getProposedSystem() != null) item.setProposedSystem(HtmlSanitizer.sanitize(req.getProposedSystem()));
        if (req.getJustification()  != null) item.setJustification(HtmlSanitizer.sanitize(req.getJustification()));
        if (req.getProposedDate()   != null) item.setProposedDate(req.getProposedDate());
        if (req.getStatus()         != null) {
            item.setStatus(req.getStatus());
            User actor = orgSecurity.currentUser().orElse(null);
            if (actor != null && "COMPLETED".equalsIgnoreCase(req.getStatus())) {
                item.setCheckedById(actor.getId());
                item.setCheckedByName(actor.getFullName());
            }
        }
        if (req.getRemark()         != null) item.setRemark(HtmlSanitizer.sanitize(req.getRemark()));
        return toResponse(repository.save(item));
    }

    /** Line items are never deleted: they are voided with a reason and stay on the record. */
    @Transactional
    public void voidRow(Long lineItemId, String reason) {
        String r = voids.requireReason(reason);
        QmsLineItem row = require(lineItemId);
        requireMayChange(row.getRecordType(), row.getRecordId());
        row.setIsDeleted(true);
        row.setVoidReason(r);
        row.setVoidedBy(voids.who());
        row.setVoidedAt(java.time.LocalDateTime.now());
        repository.save(row);
        voids.log("QmsLineItem", row.getId(), "Line item #" + row.getSrNo(), r);
    }

    // ─────────────────────────────────────────────────────────
    //  Internals
    // ─────────────────────────────────────────────────────────

    /** Line items belong to whoever is working on the record now. */
    private void requireMayChange(QmsRecordType type, Long recordId) {
        access.require(type, com.qms.module.qms.common.access.QmsAction.LINE_ITEMS);
        workflowEngine.requireCanEdit(recordLookup.findByTypeAndId(type, recordId));
    }

    private QmsLineItem require(Long id) {
        return repository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("QmsLineItem", id));
    }

    private QmsLineItemResponse toResponse(QmsLineItem i) {
        return QmsLineItemResponse.builder()
                .id(i.getId())
                .recordType(i.getRecordType())
                .recordId(i.getRecordId())
                .srNo(i.getSrNo())
                .existingSystem(i.getExistingSystem())
                .proposedSystem(i.getProposedSystem())
                .justification(i.getJustification())
                .proposedById(i.getProposedById())
                .proposedByName(i.getProposedByName())
                .proposedDate(i.getProposedDate())
                .status(i.getStatus())
                .remark(i.getRemark())
                .checkedById(i.getCheckedById())
                .checkedByName(i.getCheckedByName())
                .createdAt(i.getCreatedAt())
                .updatedAt(i.getUpdatedAt())
                .build();
    }
}
