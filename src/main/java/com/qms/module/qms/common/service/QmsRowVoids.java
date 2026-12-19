package com.qms.module.qms.common.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.service.AuditLogService;
import com.qms.module.org.service.OrgSecurityService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Rows inside a QMS record (line items, department comment requests, action
 * items, department attachment rows) are never deleted. They are voided:
 * the row keeps is_deleted = TRUE so every workflow gate, PDF and auto-spawn
 * rule skips it exactly as before, and it records who voided it, when and
 * why. The record screen still lists it, struck through.
 */
@Component
@RequiredArgsConstructor
public class QmsRowVoids {

    private final OrgSecurityService orgSecurity;
    private final AuditLogService    audit;

    /** The trimmed reason; a reason is required to void anything. */
    public String requireReason(String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 3) throw AppException.badRequest("Give a reason for voiding this row.");
        if (r.length() > 1000) throw AppException.badRequest("The reason can be at most 1000 characters.");
        return r;
    }

    /** Display name of the person voiding. */
    public String who() {
        return orgSecurity.currentUser()
                .map(u -> u.getFullName() == null || u.getFullName().isBlank() ? u.getUsername() : u.getFullName())
                .orElse("SYSTEM");
    }

    /** Audit-trail entry carrying the reason. */
    public void log(String entityType, Long id, String what, String reason) {
        audit.record()
                .action(AuditAction.VOID)
                .module(AuditModule.QMS)
                .entity(entityType, id)
                .description(what + " voided: " + reason)
                .newValue(Map.of("voidReason", reason))
                .save();
    }
}
