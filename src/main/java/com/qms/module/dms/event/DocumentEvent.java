package com.qms.module.dms.event;

import java.util.Set;

/**
 * Something happened to a document that people should hear about.
 * {@code people} are the recipients of ASKED_TO_APPROVE, the ESCALATED, READ and copy events; {@code actorId}
 * is left out of the mailing.
 */
public record DocumentEvent(Kind kind, Long documentId, Long actorId, String note, Set<Long> people) {

    public enum Kind {
        SUBMITTED, ASKED_TO_APPROVE, REVIEWED, STEP_SOON, STEP_LATE, STEP_ESCALATED, RETURNED, APPROVED, SCHEDULED, WITHDRAWN, EFFECTIVE, NOT_ALL_READ, EMERGENCY, EMERGENCY_LATE, OWNER_CHANGED,
        REVIEW_SOON, REVIEW_DUE, REVIEW_ESCALATED, READ_ASKED, READ_SOON, READ_LATE, READ_ESCALATED, EXPIRES_SOON, EXPIRED, RELATED_CHANGED,
        COPY_ISSUED, COPY_RECALLED, COPY_OVERDUE, COPY_REQUESTED, COPY_DECLINED
    }

    public static DocumentEvent of(Kind kind, Long documentId, Long actorId, String note) {
        return new DocumentEvent(kind, documentId, actorId, note, Set.of());
    }
}
