package com.qms.security.esign;

import com.qms.module.audit.entity.AuditLog;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The electronic signature (meaning + reason) of the change the current
 * request is making, set by {@link SignatureGateFilter}. Audit entries
 * built during the request copy it, so every created / changed / disabled
 * record shows who signed, what for and why.
 *
 * Call {@link #applyTo} on the request thread: audit entries are saved on
 * a background thread that cannot see the request.
 */
public final class SignatureContext {

    static final String ATTR_REASON  = "qms.esign.reason";
    static final String ATTR_MEANING = "qms.esign.meaning";

    private SignatureContext() {}

    public static String reason()  { return attr(ATTR_REASON); }
    public static String meaning() { return attr(ATTR_MEANING); }

    public static void applyTo(AuditLog entry) {
        if (entry == null) return;
        if (entry.getSignatureReason() == null)  entry.setSignatureReason(reason());
        if (entry.getSignatureMeaning() == null) entry.setSignatureMeaning(meaning());
    }

    private static String attr(String name) {
        try {
            HttpServletRequest req = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
            Object v = req.getAttribute(name);
            return v == null ? null : v.toString();
        } catch (IllegalStateException e) {
            return null;    // no request: scheduler or background thread
        }
    }
}
