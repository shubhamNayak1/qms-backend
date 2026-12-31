package com.qms.security;

import com.qms.common.product.Products;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.enums.DepartmentType;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.PermissionRepository;
import com.qms.module.user.repository.UserPermissionRepository;
import com.qms.module.user.repository.UserPermissionRepository.Right;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What a user may do right now:
 * <pre>
 *   the permissions of their roles
 *   + the QMS and DMS permissions of the role that matches a position they hold
 *   + permissions given to them personally
 *   - permissions blocked for them personally (a block always wins)
 *   - permissions of products this installation does not have
 * </pre>
 * Heading a department, or being its reviewer, is set on the department or the
 * user and not through a role. Such a person works with the QMS and DMS
 * permissions of the matching role, read from that role every time, so changing the role in
 * Admin changes them as well.
 */
@Component
@RequiredArgsConstructor
public class EffectivePermissions {

    private final UserPermissionRepository userPermissions;
    private final PermissionRepository     permissions;
    private final Products                 products;

    /** Areas whose permissions come with a position: the QMS record types and documents. */
    private static final List<String> POSITION_MODULES =
            java.util.stream.Stream.concat(QmsAction.modules().stream(), java.util.stream.Stream.of("DMS")).toList();

    /** A position and the role whose QMS and DMS permissions come with it. */
    public record HeldPosition(String position, String roleName) {}

    @Transactional(readOnly = true)
    public Set<String> of(User user) {
        Set<String> names = user.getRoles().stream()
                .flatMap(r -> r.getPermissions().stream())
                .filter(p -> products.allowsPermission(p.getModule(), p.getName()))
                .map(Permission::getName)
                .collect(Collectors.toCollection(HashSet::new));

        List<Right> rights = userPermissions.findRights(Set.of(user.getId()));
        Set<String> roles = positions(user, rights).stream().map(HeldPosition::roleName).collect(Collectors.toSet());
        if (!roles.isEmpty()) {
            names.addAll(permissions.findNamesByRolesAndModules(roles, POSITION_MODULES.stream()
                    .filter(m -> products.allowsPermission(m, null)).toList()));
        }

        LocalDateTime now = ZoneIds.nowApp();   // end times are entered in the business time zone
        for (Right r : rights) {
            // An ended or expired setting no longer counts.
            if (r.getExpiresAt() != null && r.getExpiresAt().isBefore(now)) continue;
            if ("GRANT".equals(r.getKind()) && products.allowsPermission(r.getModule(), r.getName())) names.add(r.getName());
            if ("REVOKE".equals(r.getKind())) names.remove(r.getName());
        }
        return names;
    }

    /** Positions the user holds that carry QMS and DMS permissions. */
    @Transactional(readOnly = true)
    public List<HeldPosition> positionsOf(User user) {
        return positions(user, userPermissions.findRights(Set.of(user.getId())));
    }

    private static List<HeldPosition> positions(User user, List<Right> rights) {
        List<HeldPosition> held = new ArrayList<>();
        for (Right r : rights) {   // departments they head come first, then their own, then the site
            boolean qa = DepartmentType.QA.name().equals(r.getDeptType());
            switch (r.getKind()) {
                case "HEAD" -> {
                    held.add(new HeldPosition("Head of " + r.getName(), "HOD"));
                    if (qa) held.add(new HeldPosition("Head QA", "QA_HEAD"));
                }
                case "OWN" -> {
                    if (Boolean.TRUE.equals(user.getIsDeptReviewer())) {
                        held.add(new HeldPosition("Reviewer of " + r.getName(), "REVIEWER"));
                    }
                    if (Boolean.TRUE.equals(user.getIsQaReviewer()) && qa) held.add(new HeldPosition("QA reviewer", "QA"));
                    if (DepartmentType.RA.name().equals(r.getDeptType())) {
                        held.add(new HeldPosition("Member of " + r.getName(), "RA"));
                    }
                }
                case "SITE" -> held.add(new HeldPosition("Site Head", "SITE_HEAD"));
                default -> { }   // a personal setting, not a position
            }
        }
        return held;
    }
}
