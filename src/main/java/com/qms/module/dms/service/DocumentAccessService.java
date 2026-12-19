package com.qms.module.dms.service;

import com.qms.common.exception.AppException;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.AccessLevel;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Enforces {@link Document#getAccessLevel()} and draft visibility for reads
 * (list, open, download). The same rule exists twice: {@link #canRead} for a
 * single loaded document and {@link #readableSpec} for list queries, so paging
 * and counts reflect only what the user may see.
 *
 * <ul>
 *   <li>SUPER_ADMIN reads everything.</li>
 *   <li>The owner or author of a document always reads it.</li>
 *   <li>Document managers (SUPER_ADMIN, QA_MANAGER, DOC_CONTROLLER, QA head)
 *       read every status and every level except TOP_SECRET.</li>
 *   <li>Everyone else reads only EFFECTIVE documents that are PUBLIC, or
 *       RESTRICTED to their own department.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class DocumentAccessService {

    private final OrgSecurityService   orgSecurity;
    private final DepartmentRepository departmentRepository;

    /** Who is reading, resolved once per request. */
    public record Viewer(Long userId, boolean superAdmin, boolean manager, Set<String> departments) {
        static Viewer nobody() { return new Viewer(null, false, false, Set.of()); }
    }

    public Viewer currentViewer() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return Viewer.nobody();
        Set<String> roles = new HashSet<>();
        for (GrantedAuthority a : auth.getAuthorities()) roles.add(a.getAuthority());

        boolean superAdmin = orgSecurity.isSuperAdmin();
        boolean manager = superAdmin
                || roles.contains("ROLE_QA_MANAGER")
                || roles.contains("ROLE_DOC_CONTROLLER")
                || roles.contains("ROLE_QA_HEAD")
                || orgSecurity.isCurrentUserQaHead();

        Optional<User> me = orgSecurity.currentUser();
        Set<String> depts = new HashSet<>();
        me.ifPresent(u -> {
            addLabel(depts, u.getDepartment());
            if (u.getDepartmentId() != null) {
                departmentRepository.findByIdAndIsDeletedFalse(u.getDepartmentId()).ifPresent(d -> {
                    addLabel(depts, d.getName());
                    addLabel(depts, d.getCode());
                });
            }
        });
        return new Viewer(me.map(User::getId).orElse(null), superAdmin, manager, Set.copyOf(depts));
    }

    public boolean canRead(Document doc) {
        return canRead(doc, currentViewer());
    }

    public static boolean canRead(Document doc, Viewer v) {
        if (doc == null) return false;
        if (v.superAdmin()) return true;
        if (v.userId() != null && (v.userId().equals(doc.getOwnerId()) || v.userId().equals(doc.getAuthorId()))) {
            return true;
        }
        AccessLevel level = doc.getAccessLevel() != null ? doc.getAccessLevel() : AccessLevel.PUBLIC;
        if (v.manager()) return level != AccessLevel.TOP_SECRET;
        if (doc.getStatus() != DocumentStatus.EFFECTIVE) return false;
        return switch (level) {
            case PUBLIC -> true;
            case RESTRICTED -> doc.getDepartment() != null
                    && v.departments().contains(doc.getDepartment().trim().toLowerCase(Locale.ROOT));
            default -> false;
        };
    }

    /** Throws 404 (not 403, so existence is not revealed) when the current user may not read it. */
    public Document requireReadable(Document doc) {
        if (!canRead(doc)) throw AppException.notFound("Document", doc.getId());
        return doc;
    }

    /** Query-side twin of {@link #canRead(Document, Viewer)}. */
    public static Specification<Document> readableSpec(Viewer v) {
        return (root, query, cb) -> {
            if (v.superAdmin()) return cb.conjunction();
            List<Predicate> any = new ArrayList<>();
            if (v.userId() != null) {
                any.add(cb.equal(root.get("ownerId"), v.userId()));
                any.add(cb.equal(root.get("authorId"), v.userId()));
            }
            if (v.manager()) {
                any.add(cb.notEqual(root.get("accessLevel"), AccessLevel.TOP_SECRET));
            } else {
                List<Predicate> level = new ArrayList<>();
                level.add(cb.equal(root.get("accessLevel"), AccessLevel.PUBLIC));
                if (!v.departments().isEmpty()) {
                    level.add(cb.and(
                            cb.equal(root.get("accessLevel"), AccessLevel.RESTRICTED),
                            cb.lower(cb.trim(root.get("department"))).in(v.departments())));
                }
                any.add(cb.and(
                        cb.equal(root.get("status"), DocumentStatus.EFFECTIVE),
                        cb.or(level.toArray(Predicate[]::new))));
            }
            return cb.or(any.toArray(Predicate[]::new));
        };
    }

    public Specification<Document> readableSpec() {
        return readableSpec(currentViewer());
    }

    private static void addLabel(Set<String> out, String label) {
        if (label != null && !label.isBlank()) out.add(label.trim().toLowerCase(Locale.ROOT));
    }
}
