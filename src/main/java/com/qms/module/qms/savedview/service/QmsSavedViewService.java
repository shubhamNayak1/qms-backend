package com.qms.module.qms.savedview.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.savedview.dto.QmsSavedViewRequest;
import com.qms.module.qms.savedview.dto.QmsSavedViewResponse;
import com.qms.module.qms.savedview.entity.QmsSavedView;
import com.qms.module.qms.savedview.repository.QmsSavedViewRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QmsSavedViewService {

    private static final Set<String> VALID_SCOPES  = Set.of("PRIVATE", "DEPT", "GLOBAL");
    private static final Set<String> VALID_MODULES = Set.of(
            "capa", "deviation", "incident", "changeControl", "marketComplaint"
    );

    private final QmsSavedViewRepository repo;
    private final OrgSecurityService     orgSecurity;

    public List<QmsSavedViewResponse> list(String moduleKey) {
        requireModule(moduleKey);
        User me = currentUserOrThrow();
        return repo.findVisible(moduleKey, me.getId(), me.getDepartmentId())
                .stream().map(QmsSavedViewResponse::from).toList();
    }

    @Transactional
    public QmsSavedViewResponse create(QmsSavedViewRequest req) {
        requireModule(req.getModuleKey());
        String scope = req.getScope() == null ? "PRIVATE" : req.getScope().toUpperCase();
        if (!VALID_SCOPES.contains(scope)) {
            throw AppException.badRequest("scope must be one of " + VALID_SCOPES);
        }
        User me = currentUserOrThrow();
        if (scope.equals("GLOBAL") && !orgSecurity.isSuperAdmin()) {
            throw AppException.forbidden("Only super-admin can create GLOBAL views.");
        }
        if (scope.equals("DEPT") && me.getDepartmentId() == null) {
            throw AppException.badRequest("Cannot create a DEPT view — you have no department.");
        }

        String filters = req.getFiltersJson();
        if (filters == null || filters.isBlank()) filters = "{}";
        if (!filters.trim().startsWith("{")) {
            throw AppException.badRequest("filtersJson must be a JSON object.");
        }

        QmsSavedView v = QmsSavedView.builder()
                .name(req.getName().trim())
                .moduleKey(req.getModuleKey())
                .scope(scope)
                .deptId(scope.equals("DEPT") ? me.getDepartmentId() : null)
                .ownerUserId(me.getId())
                .filtersJson(filters)
                .isDefault(false)
                .build();
        v = repo.save(v);

        if (Boolean.TRUE.equals(req.getIsDefault())) {
            setDefaultInternal(v, me.getId());
        }
        return QmsSavedViewResponse.from(v);
    }

    @Transactional
    public QmsSavedViewResponse update(Long id, QmsSavedViewRequest req) {
        QmsSavedView v = requireOwnedOrAdmin(id);
        if (req.getName() != null && !req.getName().isBlank()) v.setName(req.getName().trim());
        if (req.getFiltersJson() != null && req.getFiltersJson().trim().startsWith("{")) {
            v.setFiltersJson(req.getFiltersJson());
        }
        return QmsSavedViewResponse.from(repo.save(v));
    }

    @Transactional
    public QmsSavedViewResponse setDefault(Long id) {
        QmsSavedView v = repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("SavedView", id));
        User me = currentUserOrThrow();
        setDefaultInternal(v, me.getId());
        return QmsSavedViewResponse.from(v);
    }

    /** Saved views are never deleted: a disabled view stays listed for its owner and can be enabled again. */
    @Transactional
    public void setDisabled(Long id, boolean disabled) {
        QmsSavedView v = repo.findById(id)
                .orElseThrow(() -> AppException.notFound("SavedView", id));
        User me = currentUserOrThrow();
        if (!orgSecurity.isSuperAdmin() && !v.getOwnerUserId().equals(me.getId())) {
            throw AppException.forbidden("You can only change your own saved views.");
        }
        v.setIsDeleted(disabled);
        if (disabled) v.setIsDefault(false);
        repo.save(v);
    }

    // ── helpers ─────────────────────────────────────────────

    private void setDefaultInternal(QmsSavedView v, Long ownerId) {
        // Clear the caller's existing default for this module.
        repo.findByOwnerUserIdAndModuleKeyAndIsDefaultTrueAndIsDeletedFalse(
                        ownerId, v.getModuleKey())
                .ifPresent(prev -> {
                    if (!prev.getId().equals(v.getId())) {
                        prev.setIsDefault(false);
                        repo.save(prev);
                    }
                });
        v.setIsDefault(true);
        repo.save(v);
    }

    private QmsSavedView requireOwnedOrAdmin(Long id) {
        QmsSavedView v = repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("SavedView", id));
        User me = currentUserOrThrow();
        if (!orgSecurity.isSuperAdmin() && !v.getOwnerUserId().equals(me.getId())) {
            throw AppException.forbidden("You can only edit your own saved views.");
        }
        return v;
    }

    private User currentUserOrThrow() {
        return orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authenticated user required."));
    }

    private void requireModule(String m) {
        if (m == null || !VALID_MODULES.contains(m)) {
            throw AppException.badRequest("moduleKey must be one of " + VALID_MODULES);
        }
    }
}
