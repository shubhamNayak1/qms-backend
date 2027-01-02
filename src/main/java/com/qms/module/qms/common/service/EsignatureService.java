package com.qms.module.qms.common.service;

import com.qms.security.esign.SigningPassword;
import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.entity.QmsEsignature;
import com.qms.module.qms.common.repository.QmsEsignatureRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 21 CFR Part 11 §11.200(a)(1)(ii) — second-factor password challenge
 * executed at the moment of a workflow action. One row per successful sign.
 *
 * The caller passes the plain password from the dialog; this service checks
 * it against the current session user's bcrypt hash and throws a 403 on
 * mismatch. On success it writes an audit-grade e-signature record.
 *
 * This does NOT itself drive the workflow transition — the service that
 * calls workflowEngine.transition(...) also calls this.require(...)
 * immediately before, so the transition only runs when the signature stands.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EsignatureService {

    private static final Set<String> ALLOWED_MEANINGS = Set.of(
            "APPROVAL", "REVIEW", "AUTHORSHIP",
            "RESPONSIBILITY", "VERIFICATION", "REJECTION",
            // Phase 4 Stage 8F — reopening a closed QMS record is a
            // Part-11 attestation of its own.
            "REOPEN",
            // Phase 4 Stage 9A — admin unlocking a user account.
            // Captured as an e-sign so the audit trail names who
            // cleared the lock and why.
            "ADMIN_UNLOCK",
            // Phase 4 Stage 9D — activating a workflow definition
            // changes which moves are allowed across every live record
            // of that record type; captured as a Part-11 e-sign so the
            // audit trail names who flipped the flow and when.
            "WORKFLOW_ACTIVATE");

    private final QmsEsignatureRepository repo;
    private final OrgSecurityService      orgSecurity;
    private final SigningPassword         signingPassword;

    /**
     * Challenge the caller and persist the e-signature. Throws
     * AppException.forbidden on password mismatch or missing session user.
     */
    @Transactional
    public QmsEsignature require(String plainPassword,
                                 String meaning,
                                 String recordType,
                                 Long   recordId,
                                 String recordNumber,
                                 String action,
                                 String targetStatus,
                                 String reason) {
        if (plainPassword == null || plainPassword.isBlank()) {
            throw AppException.forbidden("E-signature password is required.");
        }
        String m = meaning == null ? "APPROVAL" : meaning.toUpperCase();
        if (!ALLOWED_MEANINGS.contains(m)) {
            throw AppException.badRequest("Unknown e-signature meaning: " + meaning);
        }

        User u = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("No authenticated user for e-signature."));
        if (!signingPassword.matches(plainPassword, u)) {
            // Note: intentionally generic message — don't leak which user just failed.
            throw AppException.forbidden("E-signature failed — password did not match.");
        }

        HttpServletRequest http = currentRequest();
        QmsEsignature s = QmsEsignature.builder()
                .userId(u.getId())
                .userName(u.getUsername())
                .userFullName(fullName(u) + SigningPassword.tester().map(t -> " (tested by " + t.username() + ")").orElse(""))
                .recordType(recordType)
                .recordId(recordId)
                .recordNumber(recordNumber)
                .action(action)
                .targetStatus(targetStatus)
                .meaning(m)
                .reason(reason)
                .ipAddress(http == null ? null : clientIp(http))
                .userAgent(http == null ? null : http.getHeader("User-Agent"))
                .signedAt(LocalDateTime.now())
                .build();
        return repo.save(s);
    }

    /**
     * Gate helper — call just before workflowEngine.transition().
     * If the target status is a terminal/decision state (APPROVED, CLOSED,
     * REJECTED, CANCELLED, VERIFIED, EFFECTIVE, NOT_EFFECTIVE), the caller
     * must have supplied a signaturePassword; we challenge + persist.
     * Non-terminal transitions pass through without a signature.
     */
    @Transactional
    public void requireIfTerminal(String targetStatus,
                                  String plainPassword,
                                  String meaning,
                                  String recordType,
                                  Long   recordId,
                                  String recordNumber,
                                  String reason) {
        if (targetStatus == null) return;
        if (!isTerminal(targetStatus)) return;
        String m = meaning != null ? meaning : defaultMeaning(targetStatus);
        require(plainPassword, m, recordType, recordId, recordNumber,
                "TRANSITION_" + targetStatus, targetStatus, reason);
    }

    /**
     * Every QMS workflow move (forward, send-back, reject, close) is a
     * signed act: the actor re-enters their password and the signature is
     * stored with its meaning. Previously only terminal targets were signed,
     * so review and approval steps in the middle of a workflow carried no
     * signature at all.
     */
    @Transactional
    public QmsEsignature requireForTransition(String targetStatus,
                                              String plainPassword,
                                              String meaning,
                                              String recordType,
                                              Long   recordId,
                                              String recordNumber,
                                              String reason) {
        String m = meaning != null ? meaning
                 : targetStatus != null ? defaultMeaning(targetStatus) : "APPROVAL";
        return require(plainPassword, m, recordType, recordId, recordNumber,
                "TRANSITION_" + (targetStatus == null ? "UNKNOWN" : targetStatus),
                targetStatus, com.qms.common.util.HtmlSanitizer.sanitize(reason));
    }

    /** Signature meaning for a named workflow action (submit, approve, …). */
    public static String meaningForAction(String action) {
        if (action == null) return "APPROVAL";
        return switch (action.toUpperCase()) {
            case "SUBMIT"            -> "AUTHORSHIP";
            case "REJECT", "CANCEL"  -> "REJECTION";
            case "REOPEN"            -> "REOPEN";
            default                  -> "APPROVAL";
        };
    }

    /** States that need Part-11 e-signature at the moment of action. */
    public static boolean isTerminal(String targetStatus) {
        if (targetStatus == null) return false;
        String s = targetStatus.toUpperCase();
        return s.equals("APPROVED") || s.equals("CLOSED") || s.equals("REJECTED")
            || s.equals("CANCELLED") || s.equals("VERIFIED")
            || s.equals("EFFECTIVE") || s.equals("NOT_EFFECTIVE");
    }

    private static String defaultMeaning(String targetStatus) {
        String s = targetStatus.toUpperCase();
        if (s.equals("REJECTED") || s.equals("CANCELLED")) return "REJECTION";
        if (s.equals("DRAFT"))            return "REVIEW";
        if (s.equals("VERIFIED"))         return "VERIFICATION";
        if (s.equals("EFFECTIVE") || s.equals("NOT_EFFECTIVE")) return "VERIFICATION";
        return "APPROVAL";
    }

    @Transactional(readOnly = true)
    public List<QmsEsignature> history(String recordType, Long recordId) {
        return repo.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderBySignedAtDesc(recordType, recordId);
    }

    private static String fullName(User u) {
        String f = u.getFirstName(), l = u.getLastName();
        if (f == null && l == null) return u.getUsername();
        return ((f == null ? "" : f) + " " + (l == null ? "" : l)).trim();
    }

    private static HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes s ? s.getRequest() : null;
    }

    private static String clientIp(HttpServletRequest r) {
        String h = r.getHeader("X-Forwarded-For");
        if (h != null && !h.isBlank()) return h.split(",")[0].trim();
        return r.getRemoteAddr();
    }
}
