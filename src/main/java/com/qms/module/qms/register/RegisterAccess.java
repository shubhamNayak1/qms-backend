package com.qms.module.qms.register;

import com.qms.common.exception.AppException;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.AuditValueSerializer;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Who may see and change the quality registers. Every right is a permission of Admin > Permissions. */
@Component("registers")
@RequiredArgsConstructor
public class RegisterAccess {

    private final QmsAccess access;
    private final OrgSecurityService org;
    private final AuditValueSerializer json;

    public boolean sees() {
        var me = access.me();
        return me.systemAccount() || holds("REGISTER_VIEW");
    }

    /** The vendor account sets things up but takes no part in quality work. */
    public boolean may(String permission) {
        return !org.isSuperAdmin() && holds(permission);
    }

    private static boolean holds(String permission) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> permission.equals(a.getAuthority()));
    }

    public User me() {
        return org.currentUser().orElseThrow(() -> AppException.forbidden("Authentication required."));
    }

    /** Two people: whoever did the work does not decide on it. */
    public void requireSomeoneElse(Long workerId, String what) {
        if (me().getId().equals(workerId)) throw AppException.forbidden("You prepared this " + what + ", so someone else has to decide on it.");
    }

    /** Keeps the state before a change for the audit trail. */
    public void before(Object row) {
        AuditContextHolder.set(AuditContext.builder().oldValue(json.serialize(row)).build());
    }

    public static String required(String value, String label) {
        if (value == null || value.isBlank()) throw AppException.badRequest(label + " is required.");
        return value.trim();
    }

    public static <T> T required(T value, String label) {
        if (value == null) throw AppException.badRequest(label + " is required.");
        return value;
    }
}
