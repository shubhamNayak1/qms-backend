package com.qms.module.user.service;

import com.qms.common.exception.AppException;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.security.UserPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Collection;

/**
 * Rules for the BaserasTech support account (users.is_system). BaserasTech sets
 * the system up with it. The customer can switch it off and on, but not change
 * it or sign in with it, so that what it did in the audit trail was done by
 * BaserasTech.
 */
final class VendorAccount {

    private static final String ROLE = "SUPER_ADMIN";

    private VendorAccount() {}

    /** Its name, password, roles and permissions are changed by BaserasTech only. */
    static void requireEditable(User target) {
        if (is(target) && !isMe(target)) {
            throw AppException.forbidden("This is the BaserasTech support account. You can switch it off or on, but not change it.");
        }
    }

    /** The customer's administrator decides about it, not BaserasTech itself. */
    static void requireMaySwitch(User target) {
        if (is(target) && isMe(target)) {
            throw AppException.forbidden("The customer's administrator switches the BaserasTech support account off and on.");
        }
    }

    /** Only BaserasTech gives the super administrator role. */
    static void requireMayGive(Collection<Role> roles, Collection<Role> already) {
        boolean adds = roles.stream().anyMatch(VendorAccount::isSuper) && already.stream().noneMatch(VendorAccount::isSuper);
        var auth = SecurityContextHolder.getContext().getAuthentication();
        boolean vendor = auth != null && auth.getAuthorities().stream().anyMatch(a -> ("ROLE_" + ROLE).equals(a.getAuthority()));
        if (adds && !vendor) throw AppException.forbidden("Only BaserasTech can give the Super Admin role.");
    }

    private static boolean is(User u)      { return Boolean.TRUE.equals(u.getIsSystem()); }
    private static boolean isSuper(Role r) { return ROLE.equals(r.getName()); }

    private static boolean isMe(User target) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserPrincipal me && me.getId().equals(target.getId());
    }
}
