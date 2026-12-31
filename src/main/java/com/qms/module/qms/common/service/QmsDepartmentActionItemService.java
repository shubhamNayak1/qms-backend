package com.qms.module.qms.common.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.dto.request.QmsDepartmentActionItemRequest;
import com.qms.module.qms.common.dto.response.QmsDepartmentActionItemResponse;
import com.qms.module.qms.common.entity.QmsDepartmentActionItem;
import com.qms.module.qms.common.entity.QmsDepartmentComment;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.repository.QmsDepartmentActionItemRepository;
import com.qms.module.qms.common.repository.QmsDepartmentCommentRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * Round-N (2026-07-04) tester CC-Point-2 · Issue 6.
 * CRUD service for the atomic action items attached to a dept-comment row.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QmsDepartmentActionItemService {

    private static final Set<String> ALLOWED_STATUSES =
            Set.of("PENDING", "IN_PROGRESS", "COMPLETED");

    private final QmsDepartmentActionItemRepository repository;
    private final QmsDepartmentCommentRepository    parentRepository;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final OrgSecurityService                orgSecurity;
    private final QmsRowVoids                       voids;
    private final QmsRecordLookupService            records;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** An action gets this many working days from the day the record was raised, unless a date is chosen. */
    private static final int DEFAULT_DAYS = 30;

    // ─── Read ────────────────────────────────────────────────

    /** Record screen: every action item, voided ones included and marked. */
    public List<QmsDepartmentActionItemResponse> listForScreen(Long deptCommentId) {
        requireParent(deptCommentId);
        return repository.findAllByDeptCommentIdOrderByCreatedAtAsc(deptCommentId)
                .stream().map(e -> {
                    QmsDepartmentActionItemResponse x = toResponse(e);
                    x.setVoided(Boolean.TRUE.equals(e.getIsDeleted()));
                    x.setVoidReason(e.getVoidReason());
                    x.setVoidedBy(e.getVoidedBy());
                    x.setVoidedAt(e.getVoidedAt());
                    return x;
                }).toList();
    }

    /** Live items only (PDFs, reminders and business logic). */
    public List<QmsDepartmentActionItemResponse> list(Long deptCommentId) {
        requireParent(deptCommentId);
        return repository
                .findAllByDeptCommentIdAndIsDeletedFalseOrderByCreatedAtAsc(deptCommentId)
                .stream().map(this::toResponse).toList();
    }

    // ─── Create ─────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.QMS,
             entityType = "QmsDepartmentActionItem",
             description = "Department action item added")
    @Transactional
    public QmsDepartmentActionItemResponse create(Long deptCommentId,
                                                    QmsDepartmentActionItemRequest req) {
        QmsDepartmentComment parent = requireParent(deptCommentId);
        // Same right as filling the comment itself.
        requireOwnDepartment(parent);
        requireDescription(req);
        QmsRecord record = openRecord(parent);
        if (req.getTargetDate() != null && req.getTargetDate().isBefore(today())) throw AppException.badRequest("Target date cannot be in the past.");

        QmsDepartmentActionItem row = QmsDepartmentActionItem.builder()
                .deptCommentId(deptCommentId)
                .description(req.getDescription().trim())
                .targetDate(req.getTargetDate() != null ? req.getTargetDate() : defaultTarget(record))
                .mandatory(!Boolean.FALSE.equals(req.getMandatory()))
                .status("PENDING")
                .build();
        return toResponse(repository.save(row));
    }

    // ─── Update ─────────────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS,
             entityType = "QmsDepartmentActionItem", entityIdArgIndex = 0,
             description = "Department action item updated")
    @Transactional
    public QmsDepartmentActionItemResponse update(Long id,
                                                    QmsDepartmentActionItemRequest req) {
        QmsDepartmentActionItem row = requireRow(id);
        QmsDepartmentComment parent = requireParent(row.getDeptCommentId());
        requireOwnDepartment(parent);
        openRecord(parent);
        boolean late = !"COMPLETED".equals(row.getStatus()) && effectiveDeadline(row) != null && effectiveDeadline(row).isBefore(today());

        if (req.getMandatory() != null) row.setMandatory(req.getMandatory());
        if (req.getActionTaken() != null) row.setActionTaken(req.getActionTaken().isBlank() ? null : req.getActionTaken().trim());
        if (req.getDescription() != null && !req.getDescription().isBlank()) {
            row.setDescription(req.getDescription().trim());
        }
        if (req.getTargetDate() != null && !req.getTargetDate().equals(row.getTargetDate())) {
            if (late || row.getExtensionDate() != null) throw AppException.badRequest("The target date has passed or was extended. Use an extension to move it.");
            if (req.getTargetDate().isBefore(today())) throw AppException.badRequest("Target date cannot be in the past.");
            row.setTargetDate(req.getTargetDate());
        }
        if (req.getStatus() != null && !req.getStatus().isBlank()) {
            String s = req.getStatus().trim().toUpperCase();
            if (!ALLOWED_STATUSES.contains(s)) {
                throw AppException.badRequest(
                        "Status must be one of " + ALLOWED_STATUSES);
            }
            if ("COMPLETED".equals(s) && !"COMPLETED".equals(row.getStatus())) {
                if (late) throw AppException.badRequest("This action is past its target date. Take an extension first, then complete it.");
                if (row.getActionTaken() == null) throw AppException.badRequest("Write down the action taken to complete it.");
            }
            row.setStatus(s);
            if ("COMPLETED".equals(s) && row.getCompletedAt() == null) {
                row.setCompletedAt(LocalDateTime.now());
                orgSecurity.currentUser().ifPresent(u -> {
                    row.setCompletedById(u.getId());
                    row.setCompletedByName(u.getFullName());
                });
            }
            if (!"COMPLETED".equals(s)) {
                // Re-opening — clear the completion stamp.
                row.setCompletedAt(null);
                row.setCompletedById(null);
                row.setCompletedByName(null);
            }
        }
        return toResponse(repository.save(row));
    }

    // ─── Void (action items are never deleted) ──────────────

    @Transactional
    public void voidRow(Long id, String reason) {
        String r = voids.requireReason(reason);
        QmsDepartmentActionItem row = requireRow(id);
        QmsDepartmentComment parent = requireParent(row.getDeptCommentId());
        requireOwnDepartment(parent);
        openRecord(parent);
        row.setIsDeleted(true);
        row.setVoidReason(r);
        row.setVoidedBy(voids.who());
        row.setVoidedAt(java.time.LocalDateTime.now());
        repository.save(row);
        voids.log("QmsDepartmentActionItem", row.getId(), "Action item", r);
    }

    // ─── Helpers ────────────────────────────────────────────

    private void requireOwnDepartment(QmsDepartmentComment parent) {
        access.requireInDepartment(parent.getRecordType(),
                com.qms.module.qms.common.access.QmsAction.DEPT_COMMENT, parent.getDepartmentId());
    }

    private QmsDepartmentActionItem requireRow(Long id) {
        return repository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Department Action Item", id));
    }

    private QmsDepartmentComment requireParent(Long deptCommentId) {
        return parentRepository.findByIdAndIsDeletedFalse(deptCommentId)
                .orElseThrow(() -> AppException.notFound(
                        "Department Comment", deptCommentId));
    }

    private void requireDescription(QmsDepartmentActionItemRequest req) {
        if (req.getDescription() == null || req.getDescription().isBlank()) {
            throw AppException.badRequest("Description is required for an action item.");
        }
    }

    private static LocalDate today() { return com.qms.common.util.ZoneIds.nowApp().toLocalDate(); }

    private QmsRecord openRecord(QmsDepartmentComment parent) {
        QmsRecord r = records.findByTypeAndId(parent.getRecordType(), parent.getRecordId());
        if (com.qms.module.qms.common.access.QmsAccess.isFinished(r.getStatus())) throw AppException.badRequest("This record is finished, so its action plans can't be changed.");
        return r;
    }

    /** 30 working days from the day the record was raised, but not after the record's own target date and not in the past. */
    private static LocalDate defaultTarget(QmsRecord r) {
        LocalDate d = com.qms.common.util.WorkDays.after(r.getCreatedAt().toLocalDate(), DEFAULT_DAYS);
        if (r.getTargetCompletionDate() != null && r.getTargetCompletionDate().isBefore(d)) d = r.getTargetCompletionDate();
        return d.isBefore(today()) ? today() : d;
    }

    private QmsDepartmentActionItemResponse toResponse(QmsDepartmentActionItem r) {
        return QmsDepartmentActionItemResponse.builder()
                .id(r.getId())
                // P1 · Batch-2 — harmonised AI-###### display number.
                .recordNumber(r.getId() == null ? null : String.format("AI-%06d", r.getId()))
                .deptCommentId(r.getDeptCommentId())
                .description(r.getDescription())
                .targetDate(r.getTargetDate())
                .status(r.getStatus())
                .mandatory(r.getMandatory())
                .actionTaken(r.getActionTaken())
                .completedAt(r.getCompletedAt())
                .completedById(r.getCompletedById())
                .completedByName(r.getCompletedByName())
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .extensionDate(r.getExtensionDate())
                .extensionReason(r.getExtensionReason())
                .build();
    }

    // ─── Batch C RED-5 — extension of an overdue action item ────

    /**
     * Record (or overwrite) a dept-declared extension on an action item
     * whose original {@code targetDate} has passed. Only the HOD of the
     * parent dept-comment's department can call this — same authority as
     * the update / delete methods above. The extension is optional but
     * the new date must be in the future.
     */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS,
             entityType = "QmsDepartmentActionItem", entityIdArgIndex = 0,
             description = "Action-item extension recorded")
    @Transactional
    public QmsDepartmentActionItemResponse recordExtension(Long id,
                                                            LocalDate newDate,
                                                            String reason) {
        QmsDepartmentActionItem row = requireRow(id);
        QmsDepartmentComment parent = requireParent(row.getDeptCommentId());
        requireOwnDepartment(parent);
        if (newDate == null) {
            throw AppException.badRequest("Extension date is required.");
        }
        if (newDate.isBefore(today())) {
            throw AppException.badRequest("Extension date must be today or later.");
        }
        openRecord(parent);
        if (reason == null || reason.isBlank()) throw AppException.badRequest("Give the reason for the extension.");
        if ("COMPLETED".equals(row.getStatus())) throw AppException.badRequest("This action is already completed.");
        LocalDate before = effectiveDeadline(row);
        if (before != null && !newDate.isAfter(before)) throw AppException.badRequest("The new date has to be after " + before + ".");
        jdbc.update("INSERT INTO qms_action_item_extension (action_item_id, previous_date, new_date, reason, extended_by, extended_at) VALUES (?, ?, ?, ?, ?, ?)",
                id, before, newDate, reason.trim(), orgSecurity.currentUser().map(u -> u.getFullName()).orElse("Not recorded"), com.qms.common.util.ZoneIds.nowApp());
        row.setExtensionDate(newDate);
        row.setExtensionReason(reason.trim());
        repository.save(row);
        return toResponse(row);
    }

    /**
     * Effective deadline of the action item — the extension if one is
     * recorded, otherwise the original target date. Null when neither
     * is set (rare — the record-level target date still applies).
     */
    public static LocalDate effectiveDeadline(QmsDepartmentActionItem row) {
        return row.getExtensionDate() != null
                ? row.getExtensionDate()
                : row.getTargetDate();
    }
}
