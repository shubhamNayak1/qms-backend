package com.qms.module.qms.common.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.org.entity.Department;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.dto.request.QmsDepartmentAttachmentDecision;
import com.qms.module.qms.common.dto.request.QmsDepartmentAttachmentRequest;
import com.qms.module.qms.common.dto.response.QmsDepartmentActionItemResponse;
import com.qms.module.qms.common.dto.response.QmsDepartmentAttachmentResponse;
import com.qms.module.qms.common.entity.QmsDepartmentActionItem;
import com.qms.module.qms.common.entity.QmsDepartmentAttachment;
import com.qms.module.qms.common.entity.QmsDepartmentComment;
import com.qms.module.qms.common.notify.QmsTurn;
import com.qms.module.qms.common.repository.QmsAttachmentVersionRepository;
import com.qms.module.qms.common.repository.QmsDepartmentActionItemRepository;
import com.qms.module.qms.common.repository.QmsDepartmentAttachmentRepository;
import com.qms.module.qms.common.repository.QmsDepartmentCommentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Manages the per-department attachment-approval rows that back the
 * {@code PENDING_ATTACHMENTS} stage on Deviation, Incident, CAPA and (soon)
 * Change Control. Mirrors the {@link QmsDepartmentCommentService} shape.
 *
 * Lifecycle of a single row:
 *
 *   PENDING   — Head QA / QA Reviewer invited a department but no upload yet
 *   PENDING   — department uploaded an attachment_ref but Head QA hasn't decided
 *   APPROVED  — Head QA accepted the attachment (final)
 *   REJECTED  — Head QA rejected; the dept must re-upload (row stays PENDING
 *               with the rejection note in decision_note + decided_at filled
 *               so the UI shows the rejection trail)
 *
 * The {@code requireDeptAttachmentsApproved} engine guard blocks the
 * {@code PENDING_ATTACHMENTS → PENDING_VERIFICATION} transition while ANY
 * row is not APPROVED.
 *
 * The polymorphic record_type + record_id pair lets us reuse the same
 * table across CC / Deviation / Incident / CAPA without duplicating code.
 *
 * Each operation is {@code @Audited} so the regulatory trail records
 * who invited / uploaded / approved / rejected each row.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QmsDepartmentAttachmentService {

    private final QmsDepartmentAttachmentRepository  attachmentRepository;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final QmsAttachmentVersionRepository     versionRepository;
    // Batch C RED-5 — action-item-linked attachments.
    private final QmsDepartmentActionItemRepository  actionItemRepository;
    private final QmsDepartmentCommentRepository     deptCommentRepository;
    private final DepartmentRepository               departmentRepository;
    private final DocumentRepository                 documentRepository;
    private final com.qms.module.dms.service.DocumentAccessService documentAccess;
    private final OrgSecurityService                 orgSecurity;
    private final QmsRowVoids                        voids;
    private final org.springframework.context.ApplicationEventPublisher events;

    /** Record screen: every row, voided ones included and marked. */
    public List<QmsDepartmentAttachmentResponse> listForScreen(QmsRecordType recordType, Long recordId) {
        return attachmentRepository.findAllByRecordTypeAndRecordIdOrderByCreatedAtAsc(recordType, recordId)
                .stream().map(e -> {
                    QmsDepartmentAttachmentResponse x = toResponse(e);
                    x.setVoided(Boolean.TRUE.equals(e.getIsDeleted()));
                    x.setVoidReason(e.getVoidReason());
                    x.setVoidedBy(e.getVoidedBy());
                    x.setVoidedAt(e.getVoidedAt());
                    return x;
                }).toList();
    }

    /** Live rows only (PDFs and business logic). */
    public List<QmsDepartmentAttachmentResponse> list(QmsRecordType recordType, Long recordId) {
        return attachmentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(recordType, recordId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * QA Reviewer / Head QA invites a department to upload its attachment.
     * Creates a fresh PENDING row.
     */
    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS,
             entityType = "QmsDepartmentAttachment",
             description = "Invited a department to upload supporting attachment")
    @Transactional
    public QmsDepartmentAttachmentResponse request(QmsRecordType recordType,
                                                    Long recordId,
                                                    QmsDepartmentAttachmentRequest req) {
        access.require(recordType, com.qms.module.qms.common.access.QmsAction.HEAD_QA_ATTACHMENT_APPROVAL);
        if (req.getDepartmentId() == null) {
            throw AppException.badRequest("departmentId is required when inviting a department.");
        }
        Department dept = departmentRepository
                .findByIdAndIsDeletedFalse(req.getDepartmentId())
                .orElseThrow(() -> AppException.notFound("Department", req.getDepartmentId()));

        // Prevent duplicate PENDING invitations for the same dept on the same record.
        boolean alreadyPending = attachmentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(recordType, recordId)
                .stream()
                .anyMatch(r -> dept.getId().equals(r.getDepartmentId())
                        && !"APPROVED".equalsIgnoreCase(r.getStatus()));
        if (alreadyPending) {
            throw AppException.badRequest(
                    "An open attachment request already exists for this department on this record.");
        }

        QmsDepartmentAttachment row = QmsDepartmentAttachment.builder()
                .recordType(recordType)
                .recordId(recordId)
                .departmentId(dept.getId())
                .departmentName(dept.getName())
                .status("PENDING")
                .build();

        QmsDepartmentAttachment saved = attachmentRepository.save(row);
        tell(saved, QmsTurn.Who.DEPARTMENT);
        log.info("Dept {} invited to upload attachment on {} {}: row id {}",
                dept.getName(), recordType, recordId, saved.getId());
        return toResponse(saved);
    }

    /**
     * Department uploads / updates the attachment reference for its row.
     * Resets any prior REJECTED decision so Head QA can re-review.
     */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS,
             entityType = "QmsDepartmentAttachment", entityIdArgIndex = 0,
             description = "Department uploaded supporting attachment")
    @Transactional
    public QmsDepartmentAttachmentResponse upload(Long rowId,
                                                   QmsDepartmentAttachmentRequest req) {
        QmsDepartmentAttachment row = requireRow(rowId);
        access.requireInDepartment(row.getRecordType(),
                com.qms.module.qms.common.access.QmsAction.DEPT_ATTACHMENT_UPLOAD, row.getDepartmentId());
        if ("APPROVED".equalsIgnoreCase(row.getStatus())) {
            throw AppException.badRequest("Cannot edit an APPROVED attachment row.");
        }
        if (req.getAttachmentRef() == null || req.getAttachmentRef().isBlank()) {
            throw AppException.badRequest("attachmentRef is required.");
        }

        // Batch C RED-5: if the request names an action_item, link it and
        // enforce the overdue-guard against the item's effective deadline.
        Long actionItemId = req.getActionItemId() != null
                ? req.getActionItemId() : row.getActionItemId();
        if (actionItemId != null) {
            QmsDepartmentActionItem item = actionItemRepository
                    .findByIdAndIsDeletedFalse(actionItemId)
                    .orElseThrow(() -> AppException.notFound("Department Action Item", actionItemId));
            enforceNotOverdue(item);
            row.setActionItemId(actionItemId);
        }

        // Batch C RED-5: multiple attachments per action item. If the row
        // being uploaded to is already filled and belongs to an action item,
        // spawn a fresh row rather than overwriting — the reference doc says
        // one action plan may have multiple supporting docs.
        boolean rowAlreadyFilled = row.getAttachmentRef() != null
                && !row.getAttachmentRef().isBlank();
        QmsDepartmentAttachment target;
        if (rowAlreadyFilled && actionItemId != null) {
            target = QmsDepartmentAttachment.builder()
                    .recordType(row.getRecordType())
                    .recordId(row.getRecordId())
                    .departmentId(row.getDepartmentId())
                    .departmentName(row.getDepartmentName())
                    .actionItemId(actionItemId)
                    .status("PENDING")
                    .build();
        } else {
            target = row;
            // Reset prior decision so Head QA's queue picks it up again.
            target.setStatus("PENDING");
            target.setDecidedById(null);
            target.setDecidedByName(null);
            target.setDecidedAt(null);
            target.setDecisionNote(null);
        }
        target.setAttachmentRef(req.getAttachmentRef().trim());
        target.setAttachmentNote(req.getAttachmentNote());
        // Stamp who uploaded, when — distinct from BaseEntity's createdAt on
        // auto-spawned placeholders.
        target.setUploadedById(orgSecurity.currentUser().map(u -> u.getId()).orElse(null));
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        target.setUploadedByName(auth != null ? auth.getName() : null);
        target.setUploadedAt(LocalDateTime.now());

        QmsDepartmentAttachment saved = attachmentRepository.save(target);

        // Phase 2 Block #8 — write a version row for this upload. Never
        // mutates saved; failures are logged and swallowed so a late-landing
        // versioning migration can't break the upload path.
        try {
            long existing = versionRepository.countByAttachmentRowIdAndIsDeletedFalse(saved.getId());
            com.qms.module.qms.common.entity.QmsAttachmentVersion v =
                    com.qms.module.qms.common.entity.QmsAttachmentVersion.builder()
                    .attachmentRowId(saved.getId())
                    .versionNo((int) existing + 1)
                    .attachmentRef(saved.getAttachmentRef())
                    .attachmentNote(saved.getAttachmentNote())
                    .uploadedById(saved.getUploadedById())
                    .uploadedByName(saved.getUploadedByName())
                    .uploadedAt(saved.getUploadedAt() != null ? saved.getUploadedAt() : LocalDateTime.now())
                    .build();
            versionRepository.save(v);
        } catch (Exception e) {
            log.warn("Could not write attachment version row for {}: {}",
                    saved.getId(), e.getMessage());
        }

        tell(saved, QmsTurn.Who.FILE_CHECKER);
        log.info("Dept attachment row {} uploaded by {} (action item {})",
                saved.getId(), saved.getDepartmentName(), actionItemId);
        return toResponse(saved);
    }

    /** All historical versions for one dept-attachment row, newest-first. */
    public java.util.List<com.qms.module.qms.common.dto.response.QmsAttachmentVersionResponse>
            versions(Long rowId) {
        requireRow(rowId); // 404 if the parent row is gone
        return versionRepository
                .findAllByAttachmentRowIdAndIsDeletedFalseOrderByVersionNoDesc(rowId)
                .stream()
                .map(com.qms.module.qms.common.dto.response.QmsAttachmentVersionResponse::from)
                .toList();
    }

    /**
     * Batch C RED-5: block uploads when an action item's effective deadline
     * (extension_date if set, else target_date) is in the past. Enforced
     * server-side even though the UI hides the upload button in that state.
     */
    private void enforceNotOverdue(QmsDepartmentActionItem item) {
        LocalDate deadline = item.getExtensionDate() != null
                ? item.getExtensionDate() : item.getTargetDate();
        if (deadline != null && deadline.isBefore(LocalDate.now())) {
            throw AppException.badRequest(
                    "Action item is overdue — record a new extension date before uploading.");
        }
    }

    /**
     * Batch C RED-5 — list the action items belonging to a specific
     * department on a record. The UI presents these in the upload dialog's
     * "pick an action plan" dropdown. Callable by the dept HOD or a QA
     * reviewer; permission is not stricter than the existing list().
     */
    public List<QmsDepartmentActionItemResponse> listActionItemsForDept(
            QmsRecordType recordType, Long recordId, Long departmentId) {
        return deptCommentRepository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(
                        recordType, recordId)
                .stream()
                .filter(c -> departmentId.equals(c.getDepartmentId()))
                .flatMap(c -> actionItemRepository
                        .findAllByDeptCommentIdAndIsDeletedFalseOrderByCreatedAtAsc(c.getId())
                        .stream())
                .map(this::toActionItemResponse)
                .toList();
    }

    private QmsDepartmentActionItemResponse toActionItemResponse(QmsDepartmentActionItem r) {
        return QmsDepartmentActionItemResponse.builder()
                .id(r.getId())
                .deptCommentId(r.getDeptCommentId())
                .description(r.getDescription())
                .targetDate(r.getTargetDate())
                .status(r.getStatus())
                .mandatory(r.getMandatory())
                .actionTaken(r.getActionTaken())
                .extensionDate(r.getExtensionDate())
                .extensionReason(r.getExtensionReason())
                .completedAt(r.getCompletedAt())
                .completedById(r.getCompletedById())
                .completedByName(r.getCompletedByName())
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .build();
    }

    /**
     * Head QA decides on a row — APPROVED or REJECTED with a decision note.
     */
    @Audited(action = AuditAction.APPROVE, module = AuditModule.QMS,
             entityType = "QmsDepartmentAttachment", entityIdArgIndex = 0,
             description = "Head QA decided a department attachment row")
    @Transactional
    public QmsDepartmentAttachmentResponse decide(Long rowId,
                                                   QmsDepartmentAttachmentDecision decision) {
        QmsDepartmentAttachment row = requireRow(rowId);
        access.require(row.getRecordType(), com.qms.module.qms.common.access.QmsAction.HEAD_QA_ATTACHMENT_APPROVAL);
        if (row.getAttachmentRef() == null || row.getAttachmentRef().isBlank()) {
            throw AppException.badRequest(
                    "Cannot decide a row that has no attachment reference yet — wait for the department to upload first.");
        }
        if (decision.getApprove() == null) {
            throw AppException.badRequest("approve flag is required (true / false).");
        }
        if (decision.getComment() == null || decision.getComment().isBlank()) {
            throw AppException.badRequest("Decision comment is required.");
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = (auth != null && auth.isAuthenticated()) ? auth.getName() : "SYSTEM";
        Long userId = orgSecurity.currentUser().map(u -> u.getId()).orElse(null);

        row.setStatus(decision.getApprove() ? "APPROVED" : "REJECTED");
        row.setDecidedById(userId);
        row.setDecidedByName(username);
        row.setDecidedAt(LocalDateTime.now());
        row.setDecisionNote(decision.getComment());

        QmsDepartmentAttachment saved = attachmentRepository.save(row);
        tell(saved, decision.getApprove() ? QmsTurn.Who.NEXT_WHEN_DONE : QmsTurn.Who.DEPARTMENT);
        log.info("Dept attachment row {} → {} by {}",
                rowId, saved.getStatus(), username);
        return toResponse(saved);
    }

    /**
     * Soft-delete a row (e.g. invited the wrong dept). Allowed only on
     * non-APPROVED rows.
     */
    @Transactional
    public void voidRow(Long rowId, String reason) {
        String r = voids.requireReason(reason);
        QmsDepartmentAttachment row = requireRow(rowId);
        access.require(row.getRecordType(), com.qms.module.qms.common.access.QmsAction.HEAD_QA_ATTACHMENT_APPROVAL);
        if ("APPROVED".equalsIgnoreCase(row.getStatus())) {
            throw AppException.badRequest("Cannot void an APPROVED attachment row.");
        }
        row.setIsDeleted(true);
        row.setVoidReason(r);
        row.setVoidedBy(voids.who());
        row.setVoidedAt(java.time.LocalDateTime.now());
        attachmentRepository.save(row);
        tell(row, QmsTurn.Who.NEXT_WHEN_DONE);
        voids.log("QmsDepartmentAttachment", row.getId(),
                "Attachment row for " + (row.getDepartmentName() == null ? "department" : row.getDepartmentName()), r);
    }

    // ── Helpers ──────────────────────────────────────────────

    private QmsDepartmentAttachment requireRow(Long id) {
        return attachmentRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Department Attachment row", id));
    }

    /**
     * Builds the response with denormalised DMS fields when {@code attachmentRef}
     * parses as a numeric DMS document id. Free-text references (legacy or
     * external-system links) leave the DMS fields null and the UI falls back
     * to the raw {@code attachmentRef} value.
     */
    private QmsDepartmentAttachmentResponse toResponse(QmsDepartmentAttachment r) {
        var b = QmsDepartmentAttachmentResponse.builder()
                .id(r.getId())
                .departmentId(r.getDepartmentId())
                .departmentName(r.getDepartmentName())
                .attachmentRef(r.getAttachmentRef())
                .attachmentNote(r.getAttachmentNote())
                .status(r.getStatus())
                .decidedById(r.getDecidedById())
                .decidedByName(r.getDecidedByName())
                .decidedAt(r.getDecidedAt())
                .decisionNote(r.getDecisionNote())
                .createdAt(r.getCreatedAt())
                .createdBy(r.getCreatedBy())
                // Batch C RED-5 — action-item linkage + uploader stamps
                .actionItemId(r.getActionItemId())
                .uploadedById(r.getUploadedById())
                .uploadedByName(r.getUploadedByName())
                .uploadedAt(r.getUploadedAt());
        if (r.getActionItemId() != null) {
            actionItemRepository.findByIdAndIsDeletedFalse(r.getActionItemId())
                    .ifPresent(a -> b.actionItemDescription(a.getDescription())
                                     .actionItemTargetDate(a.getTargetDate())
                                     .actionItemExtensionDate(a.getExtensionDate()));
        }

        // DMS resolution — best-effort, never blocks the response.
        if (r.getAttachmentRef() != null && !r.getAttachmentRef().isBlank()) {
            try {
                Long dmsId = Long.parseLong(r.getAttachmentRef().trim());
                Document doc = documentRepository.findByIdAndIsDeletedFalse(dmsId).orElse(null);
                if (doc != null) {
                    b.dmsDocumentId(doc.getId())
                     .dmsDocumentNumber(doc.getDocNumber())
                     .dmsDocumentTitle(documentAccess.canSeeTitle(doc) ? doc.getTitle() : "Protected document")
                     .dmsDocumentVersion(doc.getVersion());
                }
            } catch (NumberFormatException ignored) {
                // Free-text reference — leave DMS fields blank.
            }
        }
        return b.build();
    }

    private void tell(QmsDepartmentAttachment row, QmsTurn.Who who) {
        events.publishEvent(QmsTurn.departments(row.getRecordType(), row.getRecordId(), who, row.getDepartmentId()));
    }
}
