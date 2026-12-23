package com.qms.module.qms.common.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.exception.AppException;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.entity.QmsRecord;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Shared guard + per-record audit hooks for the five QMS record modules
 * (CAPA, Deviation, Incident, Market Complaint, Change Control).
 *
 * <ul>
 *   <li>{@link #requireNotSystemAccount()} — the bootstrap SUPER_ADMIN
 *       account administers the system; it must not raise, review or
 *       approve quality records (segregation of duties, 21 CFR 11.10(g)).</li>
 *   <li>{@link #logCreate} / {@link #logUpdate} — writes the column-level
 *       rows behind each record's "Audit trail" panel. These were never
 *       called by the QMS modules, so the panel always showed 0 changes.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QmsRecordGuard {

    /** Response keys that are derived, bulky or change on every save. */
    private static final Set<String> SKIP_KEYS = Set.of(
            "statusHistory", "createdAt", "updatedAt", "createdBy", "updatedBy",
            "version", "overdue", "daysOpen", "ageDays", "id", "recordNumber",
            "status", "allowedTransitions", "availableActions", "lineItems",
            "attachments", "deptComments", "departmentComments");

    private final OrgSecurityService     orgSecurity;
    private final RecordChangeLogService changeLog;
    private final ObjectMapper           objectMapper;

    public void requireNotSystemAccount() {
        if (isSystemAccount()) {
            throw AppException.forbidden(
                    "The system administrator account can't create, review or approve QMS records. "
                  + "Sign in as a user with the required role (initiator, HOD, QA reviewer or Head QA).");
        }
    }

    private boolean isSystemAccount() {
        return orgSecurity.isSuperAdmin()
                || orgSecurity.currentUser().map(u -> Boolean.TRUE.equals(u.getIsSystem())).orElse(false);
    }

    public boolean isHeadQa() {
        return !isSystemAccount() && orgSecurity.isCurrentUserQaHead();
    }

    /** QA reviewer or Head QA. */
    public boolean isQa() {
        return !isSystemAccount()
                && (orgSecurity.isCurrentUserQaReviewer() || orgSecurity.isCurrentUserQaHead());
    }

    /** @param action completes "Only Head QA can …" */
    public void requireHeadQa(String action) {
        if (!isHeadQa()) throw AppException.forbidden("Only Head QA can " + action + ".");
    }

    /** @param action completes "Only a QA reviewer or Head QA can …" */
    public void requireQa(String action) {
        if (!isQa()) throw AppException.forbidden("Only a QA reviewer or Head QA can " + action + ".");
    }

    /** Records who raised the record; used for send-back routing and independent review. */
    public void stampRaiser(QmsRecord record) {
        if (record.getRaisedById() != null) return;
        orgSecurity.currentUser().ifPresent(u -> record.setRaisedById(u.getId()));
    }

    public Map<String, Object> snapshot(Object dto) {
        if (dto == null) return Map.of();
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> raw = objectMapper.convertValue(dto, Map.class);
            Map<String, Object> out = new LinkedHashMap<>();
            raw.forEach((k, v) -> {
                if (SKIP_KEYS.contains(k)) return;
                if (v instanceof Collection<?> || v instanceof Map<?, ?>) return;
                out.put(k, v);
            });
            return out;
        } catch (RuntimeException e) {
            log.warn("Could not snapshot {} for the record audit trail: {}",
                    dto.getClass().getSimpleName(), e.getMessage());
            return Map.of();
        }
    }

    public void logCreate(QmsRecordType type, QmsRecord record, Object responseDto) {
        try {
            changeLog.logCreate(type.name(), record.getId(), record.getRecordNumber(), snapshot(responseDto));
        } catch (RuntimeException e) {
            log.error("Record audit (create) failed for {} {}: {}", type, record.getId(), e.getMessage());
        }
    }

    public void logUpdate(QmsRecordType type, QmsRecord record,
                          Map<String, Object> before, Object afterDto) {
        try {
            changeLog.logUpdate(type.name(), record.getId(), record.getRecordNumber(),
                    before, snapshot(afterDto), null, null);
        } catch (RuntimeException e) {
            log.error("Record audit (update) failed for {} {}: {}", type, record.getId(), e.getMessage());
        }
    }
}
