package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.qms.common.enums.QmsStatus.*;
import static com.qms.module.qms.common.access.QmsAction.*;

/**
 * Which permission moves a record on from each stage. The person at the stage
 * the record is AT makes the move, whatever comes next, so the rules also fit a
 * workflow an admin has edited.
 */
public final class QmsStageRules {

    private QmsStageRules() {}

    public enum Move { FORWARD, BACK, REJECT, CANCEL, REOPEN, REWORK }

    /** Reading order of the stages, first to last. */
    public static final List<QmsStatus> ORDER = List.of(
            DRAFT, PENDING_REVIEW, PENDING_HOD, PENDING_QA_REVIEW, PENDING_INVESTIGATION,
            PENDING_DEPT_COMMENT, PENDING_RA_REVIEW, PENDING_CUSTOMER_COMMENT, PENDING_SITE_HEAD,
            PENDING_HEAD_QA, PENDING_ATTACHMENTS, PENDING_CLOSURE, PENDING_CLOSURE_HOD, PENDING_VERIFICATION,
            PENDING_VERIFICATION_REVIEW, PENDING_FINAL_CLOSURE, CLOSED, EFFECTIVENESS_PENDING, EFFECTIVENESS_REVIEW, EFFECTIVENESS_VERIFIED, EFFECTIVENESS_FAILED,
            DEVIATION_SPAWNED, REJECTED, REOPENED, CANCELLED);

    /** Reviews the person who raised the record cannot do on it. HOD steps stay open: a department has one head. */
    private static final Set<QmsAction> INDEPENDENT = EnumSet.of(DEPT_REVIEW, QA_EVALUATION, QA_INVITE_DEPARTMENTS,
            QA_COMPLETE_COMMENTS, RA_EVALUATION, QA_CUSTOMER_COMMENT, SITE_HEAD_APPROVAL, HEAD_QA_APPROVAL,
            QA_COMPLETE_ATTACHMENTS, QA_VERIFICATION, QA_VERIFICATION_REVIEW, HEAD_QA_CLOSURE, RAISE_DEVIATION);

    public static boolean isIndependent(QmsAction action) { return INDEPENDENT.contains(action); }

    /** The permissions whose holders work on a record while it is at this stage. */
    public static Set<QmsAction> holders(QmsRecordType type, QmsStatus at) {
        if (at == null || type == null) return Set.of();
        return switch (at) {
            case PENDING_REVIEW              -> Set.of(DEPT_REVIEW);
            case PENDING_HOD                 -> Set.of(DEPT_APPROVAL);
            case PENDING_QA_REVIEW,
                 PENDING_INVESTIGATION       -> Set.of(QA_EVALUATION, QA_INVITE_DEPARTMENTS);
            case PENDING_DEPT_COMMENT        -> Set.of(QA_COMPLETE_COMMENTS, DEPT_COMMENT);
            case PENDING_RA_REVIEW           -> Set.of(RA_EVALUATION);
            case PENDING_CUSTOMER_COMMENT    -> Set.of(QA_CUSTOMER_COMMENT);
            case PENDING_SITE_HEAD           -> Set.of(SITE_HEAD_APPROVAL);
            case PENDING_HEAD_QA             -> Set.of(headQa(type));
            case PENDING_ATTACHMENTS         -> Set.of(QA_COMPLETE_ATTACHMENTS);
            case PENDING_VERIFICATION        -> type == QmsRecordType.CAPA ? Set.of(DEPT_VERIFICATION)
                                              : Set.of(verification(type), HEAD_QA_CLOSURE);
            case PENDING_VERIFICATION_REVIEW -> Set.of(QA_VERIFICATION_REVIEW, HEAD_QA_CLOSURE);
            case PENDING_CLOSURE             -> Set.of(SUBMIT);
            case PENDING_CLOSURE_HOD         -> Set.of(DEPT_APPROVAL);
            case PENDING_FINAL_CLOSURE       -> Set.of(HEAD_QA_CLOSURE);
            default -> Set.of();
        };
    }

    /** The permission needed to send a record on from one stage to the next. */
    public static QmsAction forward(QmsRecordType type, QmsStatus from, QmsStatus to) {
        if (to == CLOSED) return HEAD_QA_CLOSURE;
        if (to == DEVIATION_SPAWNED) return RAISE_DEVIATION;
        return switch (from) {
            case DRAFT                       -> SUBMIT;
            case PENDING_REVIEW              -> DEPT_REVIEW;
            case PENDING_HOD                 -> DEPT_APPROVAL;
            case PENDING_QA_REVIEW,
                 PENDING_INVESTIGATION       -> to == PENDING_DEPT_COMMENT ? QA_INVITE_DEPARTMENTS : QA_EVALUATION;
            case PENDING_DEPT_COMMENT        -> QA_COMPLETE_COMMENTS;
            case PENDING_RA_REVIEW           -> RA_EVALUATION;
            case PENDING_CUSTOMER_COMMENT    -> QA_CUSTOMER_COMMENT;
            case PENDING_SITE_HEAD           -> SITE_HEAD_APPROVAL;
            case PENDING_HEAD_QA             -> headQa(type);
            case PENDING_ATTACHMENTS         -> QA_COMPLETE_ATTACHMENTS;
            case PENDING_VERIFICATION        -> verification(type);
            case PENDING_VERIFICATION_REVIEW -> QA_VERIFICATION_REVIEW;
            case PENDING_CLOSURE             -> SUBMIT;
            case PENDING_CLOSURE_HOD         -> DEPT_APPROVAL;
            case PENDING_FINAL_CLOSURE       -> HEAD_QA_CLOSURE;
            default                          -> QA_EFFECTIVENESS_REVIEW;
        };
    }

    /**
     * @param returning the record has been at {@code to} before, on its way here
     * @param next      the next step in the workflow that is live now
     */
    public static Move kind(QmsRecordType type, QmsStatus from, QmsStatus to,
                            boolean returning, Optional<QmsStatus> next) {
        if (to == REJECTED)  return Move.REJECT;
        if (to == CANCELLED) return Move.CANCEL;
        if (isReopen(from, to)) return Move.REOPEN;
        if (to == DRAFT) return from == REJECTED || from == REOPENED ? Move.REWORK : Move.BACK;
        if (next.filter(n -> n == to).isPresent()) return Move.FORWARD;
        return returning || rank(type, to) < rank(type, from) ? Move.BACK : Move.FORWARD;
    }

    /** Finished statuses; taking a record out of one of these to be worked on again is a reopen. */
    public static boolean isReopen(QmsStatus from, QmsStatus to) {
        if (to != DRAFT && to != REOPENED) return false;
        return switch (from) {
            case CLOSED, CANCELLED, DEVIATION_SPAWNED, EFFECTIVENESS_PENDING,
                 EFFECTIVENESS_REVIEW, EFFECTIVENESS_VERIFIED, EFFECTIVENESS_FAILED -> true;
            default -> false;
        };
    }

    /** Position in {@link #ORDER}, doubled: Change Control asks the customer just after the Site Head, not before. */
    public static int rank(QmsRecordType type, QmsStatus s) {
        return type == QmsRecordType.CHANGE_CONTROL && s == PENDING_CUSTOMER_COMMENT
                ? 2 * ORDER.indexOf(PENDING_SITE_HEAD) + 1 : 2 * ORDER.indexOf(s);
    }

    /** A complaint is closed at Head QA, so it has no separate approval permission. */
    private static QmsAction headQa(QmsRecordType type) {
        return HEAD_QA_APPROVAL.existsFor(type) ? HEAD_QA_APPROVAL : HEAD_QA_CLOSURE;
    }

    private static QmsAction verification(QmsRecordType type) {
        return QA_VERIFICATION.existsFor(type) ? QA_VERIFICATION : DEPT_VERIFICATION;
    }
}
