package com.qms.module.qms.common.repository;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.access.QmsActor;
import com.qms.module.qms.common.entity.QmsDepartmentAttachment;
import com.qms.module.qms.common.entity.QmsDepartmentComment;
import com.qms.module.qms.common.entity.QmsRecord;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/**
 * Row-level filter for the QMS lists: the same rule as {@link QmsAccess#canView},
 * written as a query. Needs the record type's View permission, and then shows
 * the person's own records, their department's when they hold a department
 * permission, those their department was invited to, or all of them when they
 * hold a permission that works on every department. A system administrator sees
 * everything and changes nothing.
 */
public final class QmsVisibilitySpecification {

    private QmsVisibilitySpecification() {}

    public static <T extends QmsRecord> Specification<T> visibleToCurrentUser(QmsAccess access, QmsRecordType type) {
        return (root, query, cb) -> {
            QmsActor me = access.me();
            // Background jobs run without a user.
            if (me.systemAccount() || me.id() == null) return cb.conjunction();
            if (!me.has(type, QmsAction.VIEW)) return cb.disjunction();
            if (me.seesAll(type)) return cb.conjunction();

            List<Predicate> anyOf = new ArrayList<>();
            anyOf.add(cb.equal(root.get("raisedById"), me.id()));
            anyOf.add(cb.equal(root.get("assignedToId"), me.id()));
            Subquery<Long> team = query.subquery(Long.class);
            Root<com.qms.module.qms.investigation.Investigation> inv = team.from(com.qms.module.qms.investigation.Investigation.class);
            anyOf.add(cb.exists(team.select(inv.get("id")).where(
                    cb.equal(inv.get("recordType"), type), cb.equal(inv.get("recordId"), root.get("id")),
                    cb.equal(inv.join("memberIds"), me.id()))));
            if (!me.departments().isEmpty()) {
                if (me.seesDepartment(type)) anyOf.add(root.get("departmentId").in(me.departments()));
                if (me.has(type, QmsAction.DEPT_COMMENT)) {
                    anyOf.add(root.get("commentingDepartmentId").in(me.departments()));
                    anyOf.add(cb.exists(asked(QmsDepartmentComment.class, type, me, root, query, cb)));
                }
                if (me.has(type, QmsAction.DEPT_ATTACHMENT_UPLOAD)) {
                    anyOf.add(cb.exists(asked(QmsDepartmentAttachment.class, type, me, root, query, cb)));
                }
            }
            return cb.or(anyOf.toArray(new Predicate[0]));
        };
    }

    /** Rows asking one of the person's departments for something on this record. */
    private static <R> Subquery<Long> asked(Class<R> rows, QmsRecordType type, QmsActor me, Root<?> record,
                                            CriteriaQuery<?> query, CriteriaBuilder cb) {
        Subquery<Long> sub = query.subquery(Long.class);
        Root<R> row = sub.from(rows);
        return sub.select(row.get("id")).where(
                cb.equal(row.get("recordType"), type),
                cb.equal(row.get("recordId"), record.get("id")),
                row.get("departmentId").in(me.departments()),
                cb.isFalse(row.get("isDeleted")));
    }
}
