package com.qms.security;

import com.qms.common.util.ZoneIds;
import com.qms.module.org.entity.Department;
import com.qms.module.org.enums.DepartmentType;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.repository.SiteRepository;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.User;
import com.qms.module.user.entity.UserPermission;
import com.qms.module.user.repository.PermissionRepository;
import com.qms.module.user.repository.UserPermissionRepository;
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
    private final DepartmentRepository     departments;
    private final SiteRepository           sites;

    /** Areas whose permissions come with a position: the QMS record types and documents. */
    private static final List<String> POSITION_MODULES =
            java.util.stream.Stream.concat(QmsAction.modules().stream(), java.util.stream.Stream.of("DMS")).toList();

    /** A position and the role whose QMS and DMS permissions come with it. */
    public record HeldPosition(String position, String roleName) {}

    @Transactional(readOnly = true)
    public Set<String> of(User user) {
        Set<String> names = user.getRoles().stream()
                .flatMap(r -> r.getPermissions().stream())
                .map(Permission::getName)
                .collect(Collectors.toCollection(HashSet::new));

        Set<String> roles = positionsOf(user).stream().map(HeldPosition::roleName).collect(Collectors.toSet());
        if (!roles.isEmpty()) names.addAll(permissions.findNamesByRolesAndModules(roles, POSITION_MODULES));

        List<UserPermission> personal = userPermissions.findByUserId(user.getId());
        if (personal.isEmpty()) return names;

        Map<Long, String> byId = new HashMap<>();
        permissions.findAllById(personal.stream().map(UserPermission::getPermissionId).collect(Collectors.toSet()))
                .forEach(p -> byId.put(p.getId(), p.getName()));
        LocalDateTime now = ZoneIds.nowApp();   // end times are entered in the business time zone
        for (UserPermission up : personal) {
            String name = byId.get(up.getPermissionId());
            // An ended or expired setting no longer counts.
            if (name == null || (up.getExpiresAt() != null && up.getExpiresAt().isBefore(now))) continue;
            if (up.getGrantType() == UserPermission.GrantType.GRANT)  names.add(name);
            if (up.getGrantType() == UserPermission.GrantType.REVOKE) names.remove(name);
        }
        return names;
    }

    /** Positions the user holds that carry QMS and DMS permissions. */
    @Transactional(readOnly = true)
    public List<HeldPosition> positionsOf(User user) {
        List<HeldPosition> held = new ArrayList<>();
        for (Department d : departments.findAllByHodUserIdAndIsDeletedFalse(user.getId())) {
            held.add(new HeldPosition("Head of " + d.getName(), "HOD"));
            if (d.getDeptType() == DepartmentType.QA) held.add(new HeldPosition("Head QA", "QA_HEAD"));
        }
        Department own = user.getDepartmentId() == null ? null
                : departments.findByIdAndIsDeletedFalse(user.getDepartmentId()).orElse(null);
        if (own != null) {
            if (Boolean.TRUE.equals(user.getIsDeptReviewer())) {
                held.add(new HeldPosition("Reviewer of " + own.getName(), "REVIEWER"));
            }
            if (Boolean.TRUE.equals(user.getIsQaReviewer()) && own.getDeptType() == DepartmentType.QA) {
                held.add(new HeldPosition("QA reviewer", "QA"));
            }
            if (own.getDeptType() == DepartmentType.RA) held.add(new HeldPosition("Member of " + own.getName(), "RA"));
        }
        sites.findFirstByIsDeletedFalseOrderByIdAsc()
                .filter(s -> user.getId().equals(s.getHeadUserId()))
                .ifPresent(s -> held.add(new HeldPosition("Site Head", "SITE_HEAD")));
        return held;
    }
}
