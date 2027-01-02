package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;

import java.util.EnumSet;
import java.util.Set;

/**
 * The signed-in person as the QMS rules see them.
 *
 * @param departments   their own department, any they head and any whose absent head they stand in for
 * @param headed        only the departments they head
 * @param permissions   what they may do right now: role, position and personal settings together
 * @param systemAccount a system administrator, who never acts on quality records
 */
public record QmsActor(Long id, Set<Long> departments, Set<Long> headed,
                       Set<String> permissions, boolean systemAccount) {

    public boolean has(QmsRecordType type, QmsAction action) {
        return !systemAccount && action.existsFor(type) && permissions.contains(action.permission(type));
    }

    /** Holds a permission that works on every department, so sees every record of that type. */
    public boolean seesAll(QmsRecordType type) {
        if (systemAccount) return true;
        for (QmsAction a : QmsAction.values()) {
            if (a.reach() == QmsAction.Reach.ALL && has(type, a)) return true;
        }
        return false;
    }

    /** Holds a permission that works on their own department's records. */
    public boolean seesDepartment(QmsRecordType type) {
        for (QmsAction a : QmsAction.values()) {
            if (a.reach() == QmsAction.Reach.DEPARTMENT && has(type, a)) return true;
        }
        return false;
    }

    public boolean inDepartment(Long departmentId) {
        return departmentId != null && departments.contains(departmentId);
    }

    public boolean inAnyOf(Set<Long> departmentIds) {
        return departmentIds.stream().anyMatch(departments::contains);
    }

    /** The stage permissions this person holds for a record that is at {@code at}. */
    public Set<QmsAction> holdsAt(QmsRecordType type, QmsStatus at, Long recordDepartment, Set<Long> askedDepartments) {
        Set<QmsAction> held = EnumSet.noneOf(QmsAction.class);
        for (QmsAction a : QmsStageRules.holders(type, at)) {
            if (!has(type, a)) continue;
            boolean reaches = switch (a.reach()) {
                case DEPARTMENT -> inDepartment(recordDepartment);
                case INVITED    -> inAnyOf(askedDepartments);
                default         -> true;
            };
            if (reaches) held.add(a);
        }
        return held;
    }

    /**
     * Is the record waiting for this person now?
     *
     * @param openComments departments that still owe a comment on it
     * @param openFiles    departments with a file that is not approved yet
     * @param workedOnBefore people who worked on it before it was transferred
     */
    public boolean isNext(QmsRecordType type, QmsStatus at, Long recordDepartment, Long raiser, Long assignee,
                          Set<Long> openComments, Set<Long> openFiles, Set<Long> workedOnBefore) {
        if (systemAccount || at == null) return false;
        boolean mine = id != null && (id.equals(raiser) || id.equals(assignee));       // raised it, or it was handed over to me
        boolean barred = mine || (id != null && workedOnBefore.contains(id));          // does not review their own work
        switch (at) {
            case DRAFT, REOPENED -> {
                return mine && (has(type, QmsAction.CREATE) || has(type, QmsAction.SUBMIT));
            }
            case PENDING_CLOSURE -> {   // the initiator's own step
                return mine && has(type, QmsAction.SUBMIT);
            }
            case PENDING_DEPT_COMMENT -> {
                return openComments.isEmpty() ? has(type, QmsAction.QA_COMPLETE_COMMENTS) && !barred
                        : has(type, QmsAction.DEPT_COMMENT) && inAnyOf(openComments);
            }
            case PENDING_ATTACHMENTS -> {
                return openFiles.isEmpty() ? has(type, QmsAction.QA_COMPLETE_ATTACHMENTS) && !barred
                        : has(type, QmsAction.HEAD_QA_ATTACHMENT_APPROVAL)
                          || (has(type, QmsAction.DEPT_ATTACHMENT_UPLOAD) && inAnyOf(openFiles));
            }
            case EFFECTIVENESS_PENDING -> {
                return has(type, QmsAction.DEPT_EFFECTIVENESS_SUBMIT) && inDepartment(recordDepartment);
            }
            case EFFECTIVENESS_REVIEW -> {
                return has(type, QmsAction.QA_EFFECTIVENESS_REVIEW);
            }
            default -> {
                return holdsAt(type, at, recordDepartment, Set.of()).stream()
                        .anyMatch(a -> !barred || !QmsStageRules.isIndependent(a));
            }
        }
    }
}
