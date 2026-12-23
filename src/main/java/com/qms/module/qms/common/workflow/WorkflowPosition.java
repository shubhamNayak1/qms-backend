package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;

import java.util.EnumMap;
import java.util.Map;

/**
 * Maps a *target* status to the structural position the actor must hold
 * in order to drive a record into that status.
 *
 * Statuses that are terminal or non-restricted (DRAFT, CANCELLED, REJECTED,
 * REOPENED) are intentionally absent — the workflow graph alone gates them.
 *
 * Resolution order at runtime (see {@link com.qms.module.qms.common.workflow.QmsWorkflowEngine}):
 *   1. SUPER_ADMIN   — bypasses every positional check.
 *   2. The actor's structural role is checked against the target's
 *      requirement; if it doesn't match, FORBIDDEN.
 */
public enum WorkflowPosition {
    /** Any authenticated user — used for DRAFT-to-PENDING_HOD submissions. */
    ANY_INITIATOR,
    /**
     * Department reviewer of the record's originating department —
     * a user with {@code is_dept_reviewer = true} who belongs to the
     * same department as {@code record.departmentId}. Currently used
     * by MARKET_COMPLAINT for the DRAFT → PENDING_HOD gate so the
     * Employee who drafts the complaint isn't also the one who submits
     * it (segregation of duties per Kedar-sir spec).
     */
    DEPT_REVIEWER_OF_RECORD_DEPT,
    /** HOD of the *originating* department of the record. */
    HOD_OF_RECORD_DEPT,
    /** HOD of the department currently flagged as commenting (PENDING_DEPT_COMMENT branch). */
    HOD_OF_COMMENTING_DEPT,
    /** Member of any QA-typed department who is flagged is_qa_reviewer. */
    QA_REVIEWER,
    /** HOD of any QA-typed department. */
    QA_HEAD,
    /** Member of any RA-typed department. */
    RA,
    /** Site Head as referenced by sites.head_user_id. */
    SITE_HEAD;

    private static final Map<QmsStatus, WorkflowPosition> REQUIRED = new EnumMap<>(QmsStatus.class);

    static {
        // Round-L (2026-06-26): the new peer-review gate sits between DRAFT
        // and PENDING_HOD. The creator submits their draft (any initiator);
        // a different user in the same department flagged is_dept_reviewer
        // verifies the captured fields and forwards to the HOD. PENDING_HOD
        // is now reached only from PENDING_REVIEW, so its required position
        // moves from ANY_INITIATOR to DEPT_REVIEWER_OF_RECORD_DEPT.
        REQUIRED.put(QmsStatus.PENDING_REVIEW,          ANY_INITIATOR);
        REQUIRED.put(QmsStatus.PENDING_HOD,             DEPT_REVIEWER_OF_RECORD_DEPT);
        REQUIRED.put(QmsStatus.PENDING_QA_REVIEW,       HOD_OF_RECORD_DEPT);
        REQUIRED.put(QmsStatus.PENDING_DEPT_COMMENT,    QA_REVIEWER);
        REQUIRED.put(QmsStatus.PENDING_RA_REVIEW,       QA_REVIEWER);
        REQUIRED.put(QmsStatus.PENDING_SITE_HEAD,       RA);
        REQUIRED.put(QmsStatus.PENDING_HEAD_QA,         QA_REVIEWER);
        REQUIRED.put(QmsStatus.PENDING_INVESTIGATION,   QA_REVIEWER);
        REQUIRED.put(QmsStatus.PENDING_VERIFICATION,    QA_REVIEWER);
        REQUIRED.put(QmsStatus.CLOSED,                  QA_HEAD);
        // Accepting (or bouncing) an effectiveness check is QA's call.
        REQUIRED.put(QmsStatus.EFFECTIVENESS_PENDING,   QA_REVIEWER);
        REQUIRED.put(QmsStatus.EFFECTIVENESS_VERIFIED,  QA_REVIEWER);
        // Normally reached from Head QA approval (see requiredFor); this covers
        // an edited workflow that sends another stage here.
        REQUIRED.put(QmsStatus.PENDING_ATTACHMENTS,     QA_REVIEWER);
        // DRAFT, CANCELLED, REJECTED, REOPENED,
        // PENDING_CUSTOMER_COMMENT — left unrestricted so the existing
        // graph rules govern them. SUPER_ADMIN can always force-move.
    }

    /**
     * @return the required position for moving a record INTO {@code target},
     *         or null if no positional check applies (any allowed transition wins).
     */
    public static WorkflowPosition requiredFor(QmsStatus target) {
        return target == null ? null : REQUIRED.get(target);
    }

    /**
     * Source-aware override. Most transitions are owned solely by their
     * target's actor (e.g. only the QA Reviewer can drive anything to
     * PENDING_RA_REVIEW). A few legitimate loop-backs need to be owned
     * by the actor at the SOURCE state instead:
     *
     *  • PENDING_DEPT_COMMENT → PENDING_QA_REVIEW   (CHANGE_CONTROL / CAPA)
     *  • PENDING_DEPT_COMMENT → PENDING_INVESTIGATION (MARKET_COMPLAINT)
     *      The HOD of the commenting dept (who's filling their feedback
     *      in the accordion) needs to be able to bounce the record back
     *      if they spot a problem during commenting, AND the QA Reviewer
     *      needs to be able to advance after every dept has filled. The
     *      engine's HOD_OF_COMMENTING_DEPT check accepts both actors
     *      (commenting-dept HOD or QA Reviewer/Head) so that single
     *      target works for both scenarios.
     */
    public static WorkflowPosition requiredFor(QmsStatus from, QmsStatus to) {
        if (from == QmsStatus.PENDING_DEPT_COMMENT && to == QmsStatus.PENDING_QA_REVIEW) {
            return HOD_OF_COMMENTING_DEPT;
        }
        if (from == QmsStatus.PENDING_DEPT_COMMENT && to == QmsStatus.PENDING_INVESTIGATION) {
            return HOD_OF_COMMENTING_DEPT;
        }
        // Bringing a finished record back to life is Head QA's decision.
        if (isReopen(from, to)) return QA_HEAD;
        // Nothing leaves Head QA approval without Head QA, whatever the next stage is.
        if (from == QmsStatus.PENDING_HEAD_QA) return QA_HEAD;
        // Only the person at the current stage may reject.
        if (to == QmsStatus.REJECTED) {
            return switch (from) {
                case PENDING_ATTACHMENTS, EFFECTIVENESS_REVIEW -> QA_REVIEWER;
                default -> requiredFor(from, QmsStatus.DRAFT);
            };
        }
        // "Resend to Initiator" — any reviewer state → DRAFT. The actor at
        // the SOURCE state is the one allowed to bounce the record back
        // (per Round-2 tester feedback: every reviewer stage gets a Resend
        // button). Without these overrides the engine would look up DRAFT
        // in the target REQUIRED map (which is intentionally absent) and
        // skip the position gate entirely.
        if (to == QmsStatus.DRAFT) {
            switch (from) {
                case PENDING_REVIEW:             return DEPT_REVIEWER_OF_RECORD_DEPT;
                case PENDING_HOD:                return HOD_OF_RECORD_DEPT;
                case PENDING_QA_REVIEW:          return QA_REVIEWER;
                case PENDING_DEPT_COMMENT:       return HOD_OF_COMMENTING_DEPT;
                case PENDING_RA_REVIEW:          return RA;
                case PENDING_SITE_HEAD:          return SITE_HEAD;
                case PENDING_CUSTOMER_COMMENT:   return QA_REVIEWER;   // QA owns the customer leg
                case PENDING_HEAD_QA:            return QA_HEAD;
                case PENDING_INVESTIGATION:      return QA_REVIEWER;
                case PENDING_VERIFICATION:       return QA_REVIEWER;
                case PENDING_VERIFICATION_REVIEW:return QA_REVIEWER;
                default:                         /* fall through */
            }
        }
        return requiredFor(to);
    }

    /** Finished statuses; taking a record out of one of these to be worked on again is a reopen. */
    public static boolean isReopen(QmsStatus from, QmsStatus to) {
        if (to != QmsStatus.DRAFT && to != QmsStatus.REOPENED) return false;
        return switch (from) {
            case CLOSED, CANCELLED, DEVIATION_SPAWNED, EFFECTIVENESS_PENDING,
                 EFFECTIVENESS_REVIEW, EFFECTIVENESS_VERIFIED -> true;
            default -> false;
        };
    }

    /**
     * Record-type-aware variant — used for module-specific overrides that
     * differ from the generic graph rule. The engine prefers this overload
     * when it can supply the record type. Falls through to the 2-arg
     * version when no MC-specific rule matches.
     *
     * Currently overrides:
     *   • MARKET_COMPLAINT  DRAFT → PENDING_HOD = DEPT_REVIEWER_OF_RECORD_DEPT
     *     (per Kedar-sir spec — Employee drafts, dept Reviewer submits)
     */
    public static WorkflowPosition requiredFor(QmsRecordType type,
                                                QmsStatus from,
                                                QmsStatus to) {
        // Round-L: the old MC-only DRAFT → PENDING_HOD = DEPT_REVIEWER override
        // is now obsolete because every module goes DRAFT → PENDING_REVIEW
        // first. Kept as a defensive no-op since the transition is no longer
        // in the graph; the check still returns the right answer if it ever
        // does fire.
        if (type == QmsRecordType.MARKET_COMPLAINT
                && from == QmsStatus.DRAFT
                && to == QmsStatus.PENDING_HOD) {
            return DEPT_REVIEWER_OF_RECORD_DEPT;
        }
        return requiredFor(from, to);
    }

    /**
     * The same rule for the workflow that is live now. The rules above name the
     * person by the step a record goes TO, which only fits the built-in order.
     * When an edited workflow adds a move, or makes another move the next step,
     * it is made by whoever normally sends a record on from the step it is at.
     *
     * @param liveNext the live workflow's next step from {@code from}
     */
    public static WorkflowPosition requiredFor(QmsRecordType type, QmsStatus from, QmsStatus to,
                                               java.util.Optional<QmsStatus> liveNext) {
        WorkflowPosition usual = requiredFor(type, from, to);
        // Ending, rejecting, reopening and sending back to draft keep their own rules.
        if (to == QmsStatus.CLOSED || to == QmsStatus.REJECTED || to == QmsStatus.CANCELLED
                || to == QmsStatus.DRAFT || to == QmsStatus.REOPENED || isReopen(from, to)) return usual;
        java.util.Optional<QmsStatus> builtInNext = WorkflowTransition.primaryApprovalTarget(type, from);
        boolean builtIn = WorkflowTransition.isAllowed(type, from, to);
        boolean newNext = liveNext.filter(n -> n == to).isPresent() && !builtInNext.equals(liveNext);
        if (builtIn && !newNext) return usual;
        // A CAPA's verification is filled in by the department's HOD; the built-in move has no rule to copy.
        if (type == QmsRecordType.CAPA && from == QmsStatus.PENDING_VERIFICATION) return HOD_OF_RECORD_DEPT;
        WorkflowPosition sender = builtInNext.map(n -> requiredFor(type, from, n)).orElse(null);
        return sender != null ? sender : usual;
    }
}
