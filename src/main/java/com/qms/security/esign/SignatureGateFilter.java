package com.qms.security.esign;

import com.qms.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 21 CFR Part 11 §11.50 / §11.200 — every create, update, disable, void or
 * workflow change is an electronically signed act.
 *
 * A change request (POST / PUT / PATCH / DELETE under /api/) must carry an
 * X-ESign-Token from POST /api/v1/auth/e-sign, where the signed-in user
 * re-entered their password and gave a reason. Without a live token that
 * belongs to the same user the request is refused with 428 and code
 * ESIGN_REQUIRED, before any controller runs. The signature's meaning and
 * reason are put on the request for the audit trail.
 *
 * Not signed: signing in and MFA, the e-sign call itself, reads sent as
 * POST (search, preview, export, ping, test mail), notification read
 * state and personal preferences, a trainee's automatic progress, editor
 * image paste, machine-to-machine ingest, and changing your own password
 * (which already asks for the current password).
 */
@RequiredArgsConstructor
public class SignatureGateFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-ESign-Token";

    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private static final List<Pattern> EXEMPT = List.of(
            // sign-in, tokens, e-sign itself, password reset by e-mail
            Pattern.compile("^/api/v1/auth/.*"),
            // MFA / passkeys / trusted devices
            Pattern.compile("^/api/v1/security/(totp|webauthn|devices)/.*"),
            // notification read state and personal preferences
            Pattern.compile("^/api/v1/inapp-notify/.*"),
            Pattern.compile("^/api/v1/notify/(prefs|digest)/mine$"),
            Pattern.compile("^/api/v1/notifications/me/prefs/.*"),
            Pattern.compile("^/api/v1/qms/saved-views(/.*)?$"),
            Pattern.compile("^/api/v1/dms/my/.*"),
            Pattern.compile("^/api/v1/mobile/devices(/.*)?$"),
            // reads that use POST
            Pattern.compile("^/api/v1/reports/custom/preview$"),
            Pattern.compile("^/api/v1/dms/(settings/sample|import/check|written/preview)$"),
            Pattern.compile("^/api/v1/reports/dashboard/export/.*"),
            Pattern.compile("^/api/v1/reports/bi/refresh$"),
            Pattern.compile("^/api/v1/admin/pdf-templates/sample$"),
            Pattern.compile("^/api/v1/admin/email/templates/[^/]+/preview$"),
            Pattern.compile("^/api/v1/admin/erp-connectors/\\d+/ping$"),
            Pattern.compile("^/api/v1/admin/smtp/test-send$"),
            Pattern.compile("^/api/v1/search(/.*)?$"),
            // a trainee's automatic progress and starting an exam attempt
            Pattern.compile("^/api/v1/lms/enrollments/\\d+/progress$"),
            Pattern.compile("^/api/v1/lms/enrollments/\\d+/assessment/start$"),
            // image pasted into the rich-text editor (the form save is signed)
            Pattern.compile("^/api/v1/dms/inline-images$"),
            // machine-to-machine ingest
            Pattern.compile("^/api/v1/qms/oot/ingest$"),
            Pattern.compile("^/api/v1/integration/connectors/\\d+/ingest$"));

    /** Own password change: already asks for the current password. */
    private static final Pattern OWN_PASSWORD = Pattern.compile("^/api/v1/users/(\\d+)/change-password$");

    private final SignatureGrantStore grants;

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        if (!WRITE_METHODS.contains(req.getMethod()) || path == null || !path.startsWith("/api/")) {
            chain.doFilter(req, res); return;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal me)) {
            chain.doFilter(req, res); return;     // unauthenticated: Spring Security answers
        }
        if (isExempt(path, me.getId())) { chain.doFilter(req, res); return; }

        var grant = grants.find(req.getHeader(HEADER), me.getId());
        if (grant.isEmpty()) {
            res.setStatus(428);    // Precondition Required
            res.setContentType("application/json");
            res.setCharacterEncoding("UTF-8");
            res.getWriter().write("{\"success\":false,\"code\":\"ESIGN_REQUIRED\","
                    + "\"message\":\"This change needs your electronic signature: re-enter your password.\","
                    + "\"timestamp\":\"" + LocalDateTime.now() + "\"}");
            return;
        }
        req.setAttribute(SignatureContext.ATTR_REASON, grant.get().reason());
        req.setAttribute(SignatureContext.ATTR_MEANING, grant.get().meaning());
        chain.doFilter(req, res);
    }

    static boolean isExempt(String path, Long userId) {
        for (Pattern p : EXEMPT) if (p.matcher(path).matches()) return true;
        Matcher m = OWN_PASSWORD.matcher(path);
        return m.matches() && userId != null && userId.toString().equals(m.group(1));
    }
}
