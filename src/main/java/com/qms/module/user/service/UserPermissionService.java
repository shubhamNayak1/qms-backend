package com.qms.module.user.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.user.dto.request.UserPermissionOverrideRequest;
import com.qms.module.user.dto.response.UserPermissionOverrideResponse;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.UserPermission;
import com.qms.module.user.repository.PermissionRepository;
import com.qms.module.user.repository.UserPermissionRepository;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * UserPermissionService — grant/revoke overrides on top of role-based
 * permissions. Called from the Admin Permission matrix UI.
 *
 * Writes land in user_permissions; a login (or /auth/refresh) picks up
 * the new effective set via CustomUserDetailsService.
 */
@Service
@RequiredArgsConstructor
public class UserPermissionService {

    private final UserPermissionRepository userPermissionRepository;
    private final UserRepository           userRepository;
    private final PermissionRepository     permissionRepository;

    @Transactional(readOnly = true)
    public List<UserPermissionOverrideResponse> listForUser(Long userId) {
        requireUser(userId);
        List<UserPermission> rows = userPermissionRepository.findByUserId(userId);
        if (rows.isEmpty()) return List.of();
        Map<Long, Permission> byId = permissionRepository
                .findAllById(rows.stream().map(UserPermission::getPermissionId).toList())
                .stream().collect(Collectors.toMap(Permission::getId, p -> p));
        return rows.stream().map(r -> toResponse(r, byId.get(r.getPermissionId()))).toList();
    }

    /**
     * Bulk variant for the Permission matrix (User × Permission tab). Fetches
     * every override row for the given userIds in a single query and groups
     * the results by user id, so the frontend can render N users without N
     * network round-trips.
     *
     * Users with no override rows still appear in the returned map with an
     * empty list — the client can tell "no overrides" apart from "user not
     * loaded yet".
     */
    @Transactional(readOnly = true)
    public Map<Long, List<UserPermissionOverrideResponse>> listForUsers(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) return Map.of();
        List<UserPermission> rows = userPermissionRepository.findByUserIdIn(userIds);
        Map<Long, List<UserPermissionOverrideResponse>> result = new HashMap<>();
        for (Long id : userIds) result.put(id, new ArrayList<>());
        if (rows.isEmpty()) return result;
        Map<Long, Permission> permsById = permissionRepository
                .findAllById(rows.stream().map(UserPermission::getPermissionId).distinct().toList())
                .stream().collect(Collectors.toMap(Permission::getId, p -> p));
        for (UserPermission r : rows) {
            result.computeIfAbsent(r.getUserId(), k -> new ArrayList<>())
                  .add(toResponse(r, permsById.get(r.getPermissionId())));
        }
        return result;
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.PERMISSION,
             entityType = "UserPermissionOverride", entityIdArgIndex = 0,
             description = "User permission override granted / revoked")
    @Transactional
    public UserPermissionOverrideResponse upsert(Long userId, UserPermissionOverrideRequest req) {
        requireEditable(userId);
        Permission perm = permissionRepository.findById(req.getPermissionId())
                .orElseThrow(() -> AppException.notFound("Permission", req.getPermissionId()));
        UserPermission.GrantType type;
        try {
            type = UserPermission.GrantType.valueOf(req.getGrantType());
        } catch (IllegalArgumentException ex) {
            throw AppException.badRequest("grantType must be GRANT or REVOKE, got: " + req.getGrantType());
        }
        String actor = SecurityUtils.getCurrentUsername().orElse("SYSTEM");
        UserPermission row = userPermissionRepository
                .findById(new UserPermission.PK(userId, perm.getId()))
                .orElseGet(() -> UserPermission.builder()
                        .userId(userId)
                        .permissionId(perm.getId())
                        .build());
        row.setGrantType(type);
        row.setGrantedBy(actor);
        row.setGrantedAt(LocalDateTime.now());
        row.setReason(req.getReason());
        row.setExpiresAt(req.getExpiresAt());
        return toResponse(userPermissionRepository.save(row), perm);
    }

    /** Overrides are never deleted: the row is kept and expires now (access checks ignore expired rows). */
    @Audited(action = AuditAction.DISABLE, module = AuditModule.PERMISSION,
             entityType = "UserPermissionOverride", entityIdArgIndex = 0,
             captureNewValue = false,
             description = "User permission override ended")
    @Transactional
    public void end(Long userId, Long permissionId) {
        requireEditable(userId);
        UserPermission row = userPermissionRepository.findByUserId(userId).stream()
                .filter(r -> r.getPermissionId().equals(permissionId))
                .findFirst()
                .orElseThrow(() -> AppException.notFound("Permission override", permissionId));
        LocalDateTime now = com.qms.common.util.ZoneIds.nowApp();
        if (row.getExpiresAt() == null || row.getExpiresAt().isAfter(now)) {
            row.setExpiresAt(now);
            userPermissionRepository.save(row);
        }
    }

    private void requireUser(Long userId) {
        if (!userRepository.existsById(userId))
            throw AppException.notFound("User", userId);
    }

    private void requireEditable(Long userId) {
        VendorAccount.requireEditable(userRepository.findById(userId).orElseThrow(() -> AppException.notFound("User", userId)));
    }

    private UserPermissionOverrideResponse toResponse(UserPermission row, Permission perm) {
        return UserPermissionOverrideResponse.builder()
                .userId(row.getUserId())
                .permissionId(row.getPermissionId())
                .permissionName(perm != null ? perm.getName() : null)
                .permissionDisplay(perm != null ? perm.getDisplayName() : null)
                .module(perm != null ? perm.getModule() : null)
                .grantType(row.getGrantType().name())
                .grantedBy(row.getGrantedBy())
                .grantedAt(row.getGrantedAt())
                .reason(row.getReason())
                .expiresAt(row.getExpiresAt())
                .expired(row.getExpiresAt() != null
                        && row.getExpiresAt().isBefore(com.qms.common.util.ZoneIds.nowApp()))
                .build();
    }
}
