package com.qms.module.user.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.response.PageResponse;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.user.dto.request.AssignPermissionsRequest;
import com.qms.module.user.dto.request.CreateRoleRequest;
import com.qms.module.user.dto.response.RoleResponse;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.Role;
import com.qms.module.user.mapper.UserMapper;
import com.qms.module.user.repository.PermissionRepository;
import com.qms.module.user.repository.RoleRepository;
import com.qms.module.user.repository.RoleSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Set;


@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RoleService {

    private final RoleRepository       roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserMapper           userMapper;
    private final com.qms.common.product.Products products;

    // ─── Queries ─────────────────────────────────────────────

    public PageResponse<RoleResponse> getAll(String search, int page, int size) {
        Specification<Role> spec = RoleSpecification.filter(search);
        var pageResult = roleRepository.findAll(spec,
                PageRequest.of(page, size, Sort.by("createdAt").descending()));

        return PageResponse.of(pageResult.map(userMapper::toRoleResponse));
    }

    public List<RoleResponse> getAllFlat() { return getAllFlat(false); }

    /**
     * Disabled roles (including the legacy QA_MANAGER / QA_OFFICER / AUDITOR /
     * HOD that V18 deprecated) must not appear in role pickers —
     * UserService.resolveRoles() rejects them. The roles admin page asks for
     * them too, so they can be seen and enabled again.
     */
    public List<RoleResponse> getAllFlat(boolean includeDisabled) {
        return roleRepository.findAll()
                .stream()
                .filter(r -> includeDisabled || !Boolean.TRUE.equals(r.getIsDeleted()))
                .map(role -> enrichWithUserCount(userMapper.toRoleResponse(role), role.getId()))
                .toList();
    }

    public RoleResponse getById(Long id) {
        Role role = findById(id);
        return enrichWithUserCount(userMapper.toRoleResponse(role), role.getId());
    }

    // ─── Commands ────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.ROLE,
             entityType = "Role", description = "Role created")
    @Transactional
    public RoleResponse create(CreateRoleRequest req) {
        if (roleRepository.existsByNameAndIsDeletedFalse(req.getName())) {
            throw AppException.conflict("Role '" + req.getName() + "' already exists");
        }

        Set<Permission> permissions = resolvePermissions(req.getPermissionIds());

        Role role = Role.builder()
                .name(req.getName())
                .displayName(req.getDisplayName())
                .description(req.getDescription())
                .isSystemRole(false)
                .permissions(permissions)
                .build();

        Role saved = roleRepository.save(role);
        log.info("Role created: {} (id={})", saved.getName(), saved.getId());
        return enrichWithUserCount(userMapper.toRoleResponse(saved), saved.getId());
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.ROLE,
             entityType = "Role", entityIdArgIndex = 0)
    @Transactional
    public RoleResponse update(Long id, CreateRoleRequest req) {
        Role role = findById(id);

        if (Boolean.TRUE.equals(role.getIsSystemRole()) && req.getName() != null && !role.getName().equals(req.getName()))
            throw AppException.badRequest("The name of a built-in role cannot be changed. Change its display name instead.");
        if (!role.getName().equals(req.getName())
                && roleRepository.existsByNameAndIsDeletedFalse(req.getName())) {
            throw AppException.conflict("Role name '" + req.getName() + "' is already taken");
        }

        if (req.getName()        != null) role.setName(req.getName());
        if (req.getDisplayName() != null) role.setDisplayName(req.getDisplayName());
        if (req.getDescription() != null) role.setDescription(req.getDescription());

        return enrichWithUserCount(
                userMapper.toRoleResponse(roleRepository.save(role)), role.getId());
    }

    /**
     * Replaces the entire permission set for a role.
     * Pass an empty set to revoke all permissions.
     */
    @Audited(action = AuditAction.PERMISSION_GRANTED, module = AuditModule.ROLE,
             entityType = "Role", entityIdArgIndex = 0, description = "Role permissions updated")
    @Transactional
    public RoleResponse assignPermissions(Long roleId, AssignPermissionsRequest req) {
        Role role = findById(roleId);

        Set<Permission> newPermissions = new java.util.HashSet<>(resolvePermissions(req.getPermissionIds()));

        // Permissions of a product that is off are not shown, so the caller can't have meant to take them away.
        role.getPermissions().stream().filter(p -> !products.allowsPermission(p.getModule(), p.getName()))
                .forEach(newPermissions::add);

        requireAdminKeepsControl(role, newPermissions);

        // Clear and replace — cleaner than diffing
        role.getPermissions().clear();
        role.getPermissions().addAll(newPermissions);

        Role saved = roleRepository.save(role);
        log.info("Permissions updated for role '{}': {} permission(s)",
                saved.getName(), newPermissions.size());

        return enrichWithUserCount(userMapper.toRoleResponse(saved), saved.getId());
    }

    /**
     * Phase 4 Stage 9A — clone an existing role with a new name and
     * display name, carrying the source role's permission set. The
     * clone is never a system role (system roles are immutable
     * anchors; clones live under admin control).
     */
    @Audited(action = AuditAction.CREATE, module = AuditModule.ROLE,
             entityType = "Role", description = "Role cloned from existing role")
    @Transactional
    public RoleResponse clone(Long sourceId, String newName, String newDisplayName) {
        if (newName == null || newName.isBlank()) {
            throw AppException.badRequest("New role name is required.");
        }
        Role src = findById(sourceId);
        if (roleRepository.existsByNameAndIsDeletedFalse(newName)) {
            throw AppException.conflict("Role '" + newName + "' already exists");
        }
        Role clone = Role.builder()
                .name(newName)
                .displayName(newDisplayName != null && !newDisplayName.isBlank()
                        ? newDisplayName : newName)
                .description("Cloned from " + src.getName())
                .isSystemRole(false)
                .permissions(new java.util.HashSet<>(src.getPermissions()))
                .build();
        Role saved = roleRepository.save(clone);
        log.info("Role cloned: '{}' (id={}) → '{}' (id={}) with {} permission(s)",
                src.getName(), src.getId(), saved.getName(), saved.getId(),
                clone.getPermissions().size());
        return enrichWithUserCount(userMapper.toRoleResponse(saved), saved.getId());
    }

    /** Roles are never deleted: they are disabled (hidden from pickers) and can be enabled again. */
    @Audited(action = AuditAction.DISABLE, module = AuditModule.ROLE,
             entityType = "Role", entityIdArgIndex = 0, captureNewValue = false,
             description = "Role disabled")
    @Transactional
    public void disable(Long id) {
        Role role = findById(id);

        if (Boolean.TRUE.equals(role.getIsSystemRole())) {
            throw AppException.forbidden(
                    "System role '" + role.getName() + "' cannot be disabled.");
        }

        long userCount = roleRepository.countUsersByRoleId(id);
        if (userCount > 0) {
            throw AppException.conflict(
                    "Cannot disable role '" + role.getName()
                    + "' — it is assigned to " + userCount + " user(s). "
                    + "Reassign those users first.");
        }

        role.setIsDeleted(true);
        roleRepository.save(role);
        log.info("Role disabled: {} (id={})", role.getName(), id);
    }

    @Audited(action = AuditAction.ENABLE, module = AuditModule.ROLE,
             entityType = "Role", entityIdArgIndex = 0, captureNewValue = false,
             description = "Role enabled")
    @Transactional
    public void enable(Long id) {
        Role role = findById(id);
        role.setIsDeleted(false);
        roleRepository.save(role);
        log.info("Role enabled: {} (id={})", role.getName(), id);
    }

    /** Without these nobody at the customer could give a right back. */
    private static final Set<String> ADMIN_CORE = Set.of("ROLE_VIEW", "ROLE_MANAGE", "PERM_VIEW", "PERM_MANAGE",
            "USER_VIEW", "USER_UPDATE", "USER_MANAGE_ROLES");

    private static void requireAdminKeepsControl(Role role, Set<Permission> wanted) {
        if (!"ADMIN".equals(role.getName())) return;
        List<String> lost = role.getPermissions().stream().filter(p -> ADMIN_CORE.contains(p.getName()) && !wanted.contains(p))
                .map(Permission::getName).sorted().toList();
        if (!lost.isEmpty()) throw AppException.badRequest("The Administrator role must keep " + String.join(", ", lost)
                + ". Without them nobody could manage users and permissions any more.");
    }

    // ─── Internal helpers ────────────────────────────────────

    Role findById(Long id) {
        return roleRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Role", id));
    }

    private Set<Permission> resolvePermissions(Set<Long> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptySet();

        Set<Permission> found = permissionRepository.findAllByIdInAndIsDeletedFalse(ids);
        if (found.size() != ids.size()) {
            throw AppException.badRequest(
                    "One or more permission IDs are invalid or do not exist.");
        }
        return found;
    }

    private RoleResponse enrichWithUserCount(RoleResponse response, Long roleId) {
        long count = roleRepository.countUsersByRoleId(roleId);
        // RoleResponse is a @Builder class — rebuild with userCount populated
        return RoleResponse.builder()
                .id(response.getId())
                .name(response.getName())
                .displayName(response.getDisplayName())
                .description(response.getDescription())
                .isSystemRole(response.getIsSystemRole())
                .permissions(response.getPermissions())
                .userCount(count)
                .createdAt(response.getCreatedAt())
                .updatedAt(response.getUpdatedAt())
                .createdBy(response.getCreatedBy())
                .disabled(response.isDisabled())
                .build();
    }
}
