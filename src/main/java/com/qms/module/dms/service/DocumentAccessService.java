package com.qms.module.dms.service;

import com.qms.common.exception.AppException;
import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsAction;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.enums.AccessLevel;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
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
 *   <li>So do the people chosen to approve it.</li>
 *   <li>"View All Documents" reads every status and every level except TOP_SECRET.</li>
 *   <li>People who may review, approve or publish also read what is in review or approved,
 *       except TOP_SECRET.</li>
 *   <li>"View Documents" reads only EFFECTIVE documents that are PUBLIC, or
 *       RESTRICTED to their own department. People who must read or learn an approved version
 *       before it is effective open it already then.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class DocumentAccessService {

    private final OrgSecurityService   orgSecurity;
    private final DmsAccess            permissions;
    private final DepartmentRepository departmentRepository;
    private final com.qms.security.EffectivePermissions effective;
    private final com.qms.common.product.Products products;
    private final org.springframework.beans.factory.ObjectProvider<com.qms.module.dms.access.EarlyReaders> earlyReaders;

    /** What approvers and publishers work on. */
    private static final Set<DocumentStatus> DECIDING = Set.of(DocumentStatus.UNDER_REVIEW, DocumentStatus.APPROVED);

    /** Who is reading, resolved once per request. */
    public record Viewer(Long userId, boolean superAdmin, boolean library, boolean manager, boolean decider,
                         Set<String> departments, Set<Long> early) {
        public Viewer(Long userId, boolean superAdmin, boolean library, boolean manager, boolean decider, Set<String> departments) {
            this(userId, superAdmin, library, manager, decider, departments, Set.of());
        }
        static Viewer nobody() { return new Viewer(null, false, false, false, false, Set.of()); }
    }

    public Viewer currentViewer() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !on()) return Viewer.nobody();
        boolean superAdmin = orgSecurity.isSuperAdmin();

        Optional<User> me = orgSecurity.currentUser();
        Set<String> depts = me.map(this::departmentsOf).orElse(Set.of());
        return new Viewer(me.map(User::getId).orElse(null), superAdmin, permissions.has(DmsAction.VIEW),
                permissions.has(DmsAction.VIEW_ALL),
                permissions.has(DmsAction.APPROVE) || permissions.has(DmsAction.CHECK) || permissions.has(DmsAction.PUBLISH), Set.copyOf(depts), me.map(u -> earlyFor(u.getId())).orElse(Set.of()));
    }

    /** Approved versions this person has to know before they are in use. */
    private Set<Long> earlyFor(Long userId) {
        return earlyReaders.stream().flatMap(e -> e.documentsFor(userId).stream()).collect(java.util.stream.Collectors.toSet());
    }

    /** The names and codes of this person's department, in lower case. */
    public Set<String> departmentsOf(User u) {
        Set<String> depts = new HashSet<>();
        addLabel(depts, u.getDepartment());
        if (u.getDepartmentId() != null) {
            departmentRepository.findByIdAndIsDeletedFalse(u.getDepartmentId()).ifPresent(d -> {
                addLabel(depts, d.getName());
                addLabel(depts, d.getCode());
            });
        }
        return depts;
    }

    /** Whether someone else may read this document. */
    public boolean canRead(Document doc, User u) { return canRead(doc, viewer(u, earlyFor(u.getId()))); }

    /** Whether someone else may read this document once it is effective. */
    public boolean canReadInUse(Document doc, User u) { return canRead(doc, viewer(u, Set.of(doc.getId()))); }

    private Viewer viewer(User u, Set<Long> early) {
        Set<String> has = effective.of(u);
        return new Viewer(u.getId(), u.getRoles().stream().anyMatch(r -> "SUPER_ADMIN".equals(r.getName())),
                has.contains(DmsAction.VIEW.permission()), has.contains(DmsAction.VIEW_ALL.permission()),
                has.contains(DmsAction.APPROVE.permission()) || has.contains(DmsAction.CHECK.permission()) || has.contains(DmsAction.PUBLISH.permission()),
                departmentsOf(u), early);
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
        if (level != AccessLevel.TOP_SECRET
                && (v.manager() || (v.decider() && DECIDING.contains(doc.getStatus())))) return true;
        if (v.userId() != null && doc.getApprovals().stream().anyMatch(a ->
                v.userId().equals(a.getApproverId()) && a.getDecision() != DocumentStatus.WITHDRAWN)) return true;
        if (!v.library() || !(doc.isEffective() || doc.getStatus() == DocumentStatus.APPROVED && doc.getId() != null && v.early().contains(doc.getId()))) return false;
        return switch (level) {
            case PUBLIC -> true;
            case RESTRICTED -> doc.getDepartment() != null
                    && v.departments().contains(doc.getDepartment().trim().toLowerCase(Locale.ROOT));
            default -> false;
        };
    }

    /**
     * Whether the title may be shown where a QMS record links to the document.
     * The link itself is no secret; the title of a protected document is.
     */
    public boolean canSeeTitle(Document doc) {
        if (!on()) return false;
        return doc.getAccessLevel() == null || doc.getAccessLevel() == AccessLevel.PUBLIC
                || doc.getAccessLevel() == AccessLevel.RESTRICTED || canRead(doc);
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
            if (v.userId() != null) {
                var sub = query.subquery(Long.class);
                var a = sub.from(DocumentApproval.class);
                sub.select(a.get("id")).where(cb.equal(a.get("document"), root),
                        cb.equal(a.get("approverId"), v.userId()),
                        cb.notEqual(a.get("decision"), DocumentStatus.WITHDRAWN));
                any.add(cb.exists(sub));
            }
            if (v.manager()) {
                any.add(cb.notEqual(root.get("accessLevel"), AccessLevel.TOP_SECRET));
            } else if (v.decider()) {
                any.add(cb.and(cb.notEqual(root.get("accessLevel"), AccessLevel.TOP_SECRET),
                        root.get("status").in(DECIDING)));
            }
            if (v.library() && !v.manager()) {
                List<Predicate> level = new ArrayList<>();
                level.add(cb.equal(root.get("accessLevel"), AccessLevel.PUBLIC));
                if (!v.departments().isEmpty()) {
                    level.add(cb.and(
                            cb.equal(root.get("accessLevel"), AccessLevel.RESTRICTED),
                            cb.lower(cb.trim(root.get("department"))).in(v.departments())));
                }
                any.add(cb.and(
                        v.early().isEmpty() ? cb.equal(root.get("status"), DocumentStatus.EFFECTIVE)
                                : cb.or(cb.equal(root.get("status"), DocumentStatus.EFFECTIVE), root.get("id").in(v.early())),
                        cb.or(level.toArray(Predicate[]::new))));
            }
            // no rights at all: an empty OR matches nothing
            return cb.or(any.toArray(Predicate[]::new));
        };
    }

    public Specification<Document> readableSpec() {
        return readableSpec(currentViewer());
    }

    /** Without DMS in this installation nobody reads documents, also not through a link or the search. */
    private boolean on() { return products.isOn(com.qms.common.product.Product.DMS); }

    private static void addLabel(Set<String> out, String label) {
        if (label != null && !label.isBlank()) out.add(label.trim().toLowerCase(Locale.ROOT));
    }
}
