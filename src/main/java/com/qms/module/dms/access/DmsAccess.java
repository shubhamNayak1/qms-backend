package com.qms.module.dms.access;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.dms.entity.Document;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

/** The one place that reads the DMS permissions an admin gives or takes away. */
@Component
@RequiredArgsConstructor
public class DmsAccess {

    private final OrgSecurityService orgSecurity;

    public boolean has(DmsAction action) {
        if (orgSecurity.isSuperAdmin()) return true;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> action.permission().equals(a.getAuthority()));
    }

    public void require(DmsAction... anyOf) {
        if (Arrays.stream(anyOf).noneMatch(this::has)) throw missing(anyOf);
    }

    /** Edit, submit, withdraw: anyone's with "Update Documents", one's own with "Upload Documents". */
    public boolean mayWork(Document doc) {
        Long me = Me.id();
        return has(DmsAction.UPDATE) || (has(DmsAction.UPLOAD) && me != null && (me.equals(doc.getOwnerId()) || me.equals(doc.getAuthorId())));
    }

    /** Versions, approvals and readers: people who decide on documents, and those who look after this one. */
    public boolean maySeeHistory(Document doc) {
        Long me = Me.id();
        return has(DmsAction.VIEW_ALL) || has(DmsAction.APPROVE) || has(DmsAction.CHECK) || (me != null && (me.equals(doc.getOwnerId()) || me.equals(doc.getAuthorId())));
    }

    public void requireHistory(Document doc) { if (!maySeeHistory(doc)) throw missing(DmsAction.VIEW_ALL); }

    public static AppException missing(DmsAction... anyOf) {
        return AppException.forbidden("You need the permission "
                + Arrays.stream(anyOf).map(a -> "\"" + a.label() + "\"").collect(Collectors.joining(" or "))
                + " for this. An admin can give it in Admin > Permissions.");
    }
}
