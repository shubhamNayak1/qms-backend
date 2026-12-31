package com.qms.module.security.accessreview.service;

import com.qms.common.product.Products;
import com.qms.common.exception.AppException;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Phase 4 Stage 4 Block #6 — Effective-Permissions viewer.
 *
 * Read-only aggregator that explains "what can user X do, and why?".
 * The DTO carries both the flat union (useful for client-side gating)
 * and the per-role breakdown (useful for the admin viewer and for
 * access-review audits).
 */
@Service
@RequiredArgsConstructor
public class EffectivePermissionsService {

    private final UserRepository users;
    private final Products products;
    private final com.qms.security.EffectivePermissions effective;

    @Transactional(readOnly = true)
    public EffectivePermissionsDto resolve(Long userId) {
        User u = users.findById(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));

        List<RoleRow> rows = new ArrayList<>();
        Set<String> union = new TreeSet<>(effective.of(u));
        for (Role r : u.getRoles()) {
            Set<String> perms = new TreeSet<>();
            for (Permission p : r.getPermissions()) {
                if (products.allowsPermission(p.getModule(), p.getName())) perms.add(p.getName());
            }
            rows.add(RoleRow.builder()
                    .roleId(r.getId())
                    .roleName(r.getName())
                    .permissions(perms)
                    .build());
        }
        rows.sort(Comparator.comparing(RoleRow::getRoleName,
                Comparator.nullsLast(String::compareTo)));

        return EffectivePermissionsDto.builder()
                .userId(u.getId())
                .username(u.getUsername())
                .roles(rows)
                .flatPermissions(union)
                .build();
    }

    @Getter @Builder
    public static class EffectivePermissionsDto {
        private final Long           userId;
        private final String         username;
        private final List<RoleRow>  roles;
        private final Set<String>    flatPermissions;
    }

    @Getter @Builder
    public static class RoleRow {
        private final Long         roleId;
        private final String       roleName;
        private final Set<String>  permissions;
    }
}
