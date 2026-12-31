package com.qms.module.audit.repository;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.AuditOutcome;
import com.qms.module.audit.entity.AuditLog;
import com.qms.module.user.entity.User;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class AuditLogSpecification {

    private AuditLogSpecification() {}

    private static <T> Subquery<T> vendors(CriteriaQuery<?> query, String field, Class<T> type) {
        Subquery<T> sub = query.subquery(type);
        Root<User> user = sub.from(User.class);
        return sub.select(user.get(field)).where(user.get("isSystem").in(true));
    }

    public static Specification<AuditLog> filter(Long userId, String username,
                                                  AuditAction action, AuditModule module,
                                                  String entityType, Long entityId,
                                                  AuditOutcome outcome, String ipAddress,
                                                  LocalDateTime from, LocalDateTime to, Boolean vendor) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // 21 CFR 11.10(e): the audit trail must show every action by every
            // user. Actions by system/bootstrap accounts (SUPER_ADMIN) used to
            // be filtered out here, which hid administrator activity from
            // inspectors. They are now always listed.

            // The support account can be shown apart, but is never left out unasked.
            if (vendor != null) {
                Predicate byId   = root.get("userId").in(vendors(query, "id", Long.class));
                Predicate byName = root.get("username").in(vendors(query, "username", String.class));
                predicates.add(vendor ? cb.or(byId, byName)
                        : cb.and(cb.or(cb.isNull(root.get("userId")), cb.not(byId)),
                                 cb.or(cb.isNull(root.get("username")), cb.not(byName))));
            }

            if (userId != null) {
                predicates.add(cb.equal(root.get("userId"), userId));
            }
            if (username != null && !username.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("username")),
                        "%" + username.toLowerCase() + "%"));
            }
            if (action != null) {
                predicates.add(cb.equal(root.get("action"), action));
            }
            if (module != null) {
                predicates.add(cb.equal(root.get("module"), module));
            }
            if (entityType != null && !entityType.isBlank()) {
                predicates.add(cb.equal(root.get("entityType"), entityType));
            }
            if (entityId != null) {
                predicates.add(cb.equal(root.get("entityId"), entityId));
            }
            if (outcome != null) {
                predicates.add(cb.equal(root.get("outcome"), outcome));
            }
            if (ipAddress != null && !ipAddress.isBlank()) {
                predicates.add(cb.equal(root.get("ipAddress"), ipAddress));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("timestamp"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("timestamp"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
