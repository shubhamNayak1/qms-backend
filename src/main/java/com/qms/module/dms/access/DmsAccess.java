package com.qms.module.dms.access;

import com.qms.common.exception.AppException;
import com.qms.common.product.ProductInterceptor;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.dms.entity.Document;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/** The one place that reads the DMS permissions an admin gives or takes away. */
@Component
@RequiredArgsConstructor
public class DmsAccess {

    /** Decisions on quality records: for the customer's own people, never for the BaserasTech support account. */
    private static final Set<DmsAction> DECISIONS = EnumSet.of(DmsAction.CHECK, DmsAction.APPROVE, DmsAction.PUBLISH,
            DmsAction.REVIEW, DmsAction.CHANGE, DmsAction.OBSOLETE, DmsAction.EMERGENCY, DmsAction.CERTIFY);

    private final OrgSecurityService orgSecurity;

    /** The BaserasTech support account. */
    boolean supportAccount() { return orgSecurity.isSuperAdmin(); }

    public boolean has(DmsAction action) {
        if (supportAccount()) return !DECISIONS.contains(action);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> action.permission().equals(a.getAuthority()));
    }

    public void require(DmsAction... anyOf) {
        if (Arrays.stream(anyOf).anyMatch(this::has)) return;
        throw supportAccount() ? AppException.forbidden(ProductInterceptor.VENDOR_CANNOT_SIGN) : missing(anyOf);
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

    /** Who has which numbered copy of the document. */
    public boolean maySeeCopies(Document doc) {
        Long me = Me.id();
        return has(DmsAction.VIEW_ALL) || has(DmsAction.ISSUE_COPY) || has(DmsAction.APPROVE) || (me != null && (me.equals(doc.getOwnerId()) || me.equals(doc.getAuthorId())));
    }

    public void requireHistory(Document doc) { if (!maySeeHistory(doc)) throw missing(DmsAction.VIEW_ALL); }

    public static AppException missing(DmsAction... anyOf) {
        return AppException.forbidden("You need the permission "
                + Arrays.stream(anyOf).map(a -> "\"" + a.label() + "\"").collect(Collectors.joining(" or "))
                + " for this. An admin can give it in Admin > Permissions.");
    }
}
