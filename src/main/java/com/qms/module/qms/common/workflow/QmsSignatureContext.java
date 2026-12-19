package com.qms.module.qms.common.workflow;

import com.qms.module.qms.common.dto.request.WorkflowActionRequest;
import com.qms.module.qms.common.service.EsignatureService;

import java.util.function.Supplier;

/**
 * Carries the e-signature for one workflow request from the controller to
 * {@link QmsWorkflowEngine#transition}, which verifies and stores it inside
 * the same transaction as the status change — after the role and state
 * guards have passed. A failed move therefore never leaves a signature row
 * behind, and a wrong password rolls the whole move back.
 *
 * Only the named workflow endpoints (submit / approve / reject / close /
 * cancel) set it, so internal or scheduled transitions are unaffected.
 */
public final class QmsSignatureContext {

    public record Signature(String password, String meaning, String action) {}

    private static final ThreadLocal<Signature> CURRENT = new ThreadLocal<>();

    private QmsSignatureContext() {}

    /** Run a controller action with the caller's signature in scope. */
    public static <T> T signed(WorkflowActionRequest body, String action, Supplier<T> work) {
        String meaning = body != null && body.getSignatureMeaning() != null
                ? body.getSignatureMeaning().toUpperCase()
                : EsignatureService.meaningForAction(action);
        CURRENT.set(new Signature(
                body == null ? null : body.getSignaturePassword(),
                meaning,
                action == null ? "ACTION" : action.toUpperCase()));
        try {
            return work.get();
        } finally {
            CURRENT.remove();
        }
    }

    /** Returns the pending signature once; later transitions in the same request see null. */
    static Signature consume() {
        Signature s = CURRENT.get();
        CURRENT.remove();
        return s;
    }
}
