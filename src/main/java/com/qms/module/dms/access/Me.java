package com.qms.module.dms.access;

import com.qms.security.UserPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** The signed-in person. */
public final class Me {
    private Me() {}

    private static Authentication auth() { return SecurityContextHolder.getContext().getAuthentication(); }

    public static Long id() { return auth() != null && auth().getPrincipal() instanceof UserPrincipal p ? p.getId() : null; }

    public static String name() { return auth() != null && auth().getName() != null ? auth().getName() : "SYSTEM"; }
}
