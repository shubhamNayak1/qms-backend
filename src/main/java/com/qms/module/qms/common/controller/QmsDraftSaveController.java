package com.qms.module.qms.common.controller;

import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.changecontrol.entity.ChangeControl;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.complaint.entity.MarketComplaint;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.incident.entity.Incident;
import com.qms.module.user.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

/**
 * Phase 4 Stage 6E — Draft save on every workflow stage.
 *
 * Lets the current assignee (or raiser) save partial field changes on a
 * record at any non-terminal status without triggering a workflow move.
 * Useful at reviewer stages where the per-module update endpoint
 * typically requires DRAFT.
 *
 * Only a whitelist of "safe" fields is writable here — the mapped-
 * superclass columns that are free-text or picklist-ish:
 *
 *   title, description, category, priority, target_completion_date
 *
 * Status changes, assignee changes, closure fields, approval
 * signatures — none of those can be touched via this endpoint; those
 * remain workflow-driven. Writes go through the Phase 4 Stage 1D
 * change-log so the audit trail picks up each field edit.
 */
@RestController
@RequestMapping("/api/v1/qms/{recordType}/{id}")
@RequiredArgsConstructor
@Tag(name = "QMS · Draft save (any stage)")
@SecurityRequirement(name = "bearerAuth")
public class QmsDraftSaveController {

    private static final Map<String, Class<? extends QmsRecord>> SUBTYPES = Map.of(
            "CAPA",             Capa.class,
            "DEVIATION",        Deviation.class,
            "CHANGE_CONTROL",   ChangeControl.class,
            "INCIDENT",         Incident.class,
            "MARKET_COMPLAINT", MarketComplaint.class);

    private static final Set<String> SAFE_FIELDS = Set.of(
            "title", "description", "category", "priority",
            "targetCompletionDate");

    private static final Set<QmsStatus> TERMINAL_STATUSES = Set.of(
            QmsStatus.CLOSED, QmsStatus.CANCELLED, QmsStatus.REJECTED,
            QmsStatus.DEVIATION_SPAWNED);

    @PersistenceContext
    private EntityManager em;

    private final OrgSecurityService       orgSecurity;
    private final RecordChangeLogService   changeLog;

    @PostMapping("/draft-save")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Save partial field changes at any workflow stage (non-terminal). "
                       + "Current assignee, raiser, or SUPER_ADMIN only.")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> save(
            @PathVariable String recordType,
            @PathVariable Long   id,
            @RequestBody  Map<String, Object> body) {

        Class<? extends QmsRecord> cls = SUBTYPES.get(
                recordType == null ? "" : recordType.toUpperCase());
        if (cls == null) throw AppException.badRequest("Unknown recordType: " + recordType);

        QmsRecord record = em.find(cls, id);
        if (record == null || Boolean.TRUE.equals(record.getIsDeleted())) {
            throw AppException.notFound(recordType, id);
        }
        if (TERMINAL_STATUSES.contains(record.getStatus())) {
            throw AppException.badRequest(
                    "Cannot draft-save a record in terminal status " + record.getStatus());
        }

        Long me = orgSecurity.currentUser().map(User::getId)
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        boolean isOwner = (record.getRaisedById() != null && record.getRaisedById().equals(me))
                       || (record.getAssignedToId() != null && record.getAssignedToId().equals(me));
        if (!orgSecurity.isSuperAdmin() && !isOwner) {
            throw AppException.forbidden(
                    "Only the current assignee, original raiser, or SUPER_ADMIN may draft-save.");
        }

        int applied = 0;
        for (var e : body.entrySet()) {
            String key = e.getKey();
            if (!SAFE_FIELDS.contains(key)) continue;
            Object oldVal = read(record, key);
            Object newVal = coerce(key, e.getValue());
            if (java.util.Objects.equals(oldVal, newVal)) continue;
            write(record, key, newVal);
            changeLog.logOne(record.getRecordType().name(), record.getId(), record.getRecordNumber(),
                    key, humanLabel(key),
                    oldVal == null ? null : oldVal.toString(),
                    newVal == null ? null : newVal.toString(),
                    RecordChangeLog.ChangeKind.UPDATE,
                    "Draft save at stage " + record.getStatus(),
                    null);
            applied++;
        }
        em.merge(record);

        return ApiResponse.ok("Draft saved", Map.of(
                "recordType",      recordType,
                "id",              id,
                "status",          record.getStatus().name(),
                "fieldsChanged",   applied));
    }

    // ── reflection-ish helpers scoped to the safe-field whitelist ──

    private static Object read(QmsRecord r, String field) {
        return switch (field) {
            case "title"                 -> r.getTitle();
            case "description"           -> r.getDescription();
            case "category"              -> r.getCategory();
            case "priority"              -> r.getPriority();
            case "targetCompletionDate"  -> r.getTargetCompletionDate();
            default                       -> null;
        };
    }

    private static void write(QmsRecord r, String field, Object value) {
        switch (field) {
            case "title"                 -> r.setTitle(value == null ? null : value.toString());
            case "description"           -> r.setDescription(value == null ? null : value.toString());
            case "category"              -> r.setCategory(value == null ? null : value.toString());
            case "priority"              -> {
                if (value == null) {
                    r.setPriority(null);
                } else {
                    try { r.setPriority(com.qms.common.enums.Priority.valueOf(value.toString().toUpperCase())); }
                    catch (IllegalArgumentException ignore) {}
                }
            }
            case "targetCompletionDate"  -> r.setTargetCompletionDate(value == null ? null : (LocalDate) value);
            default                       -> {}
        }
    }

    private static Object coerce(String field, Object raw) {
        if (raw == null) return null;
        return switch (field) {
            case "targetCompletionDate" -> {
                try { yield LocalDate.parse(raw.toString()); }
                catch (Exception e) {
                    throw AppException.badRequest("targetCompletionDate must be an ISO date (YYYY-MM-DD).");
                }
            }
            default -> raw.toString();
        };
    }

    private static String humanLabel(String field) {
        return switch (field) {
            case "title"                 -> "Title";
            case "description"           -> "Description";
            case "category"              -> "Category";
            case "priority"              -> "Priority";
            case "targetCompletionDate"  -> "Target completion date";
            default                       -> field;
        };
    }
}
