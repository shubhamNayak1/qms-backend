package com.qms.security;

import com.qms.module.org.entity.Department;
import com.qms.module.org.enums.DepartmentType;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.repository.SiteRepository;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.entity.UserPermission;
import com.qms.module.user.repository.PermissionRepository;
import com.qms.module.user.repository.UserPermissionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EffectivePermissionsTest {

    private final UserPermissionRepository personal = mock(UserPermissionRepository.class);
    private final PermissionRepository permissions = mock(PermissionRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final SiteRepository sites = mock(SiteRepository.class);
    private final EffectivePermissions effective = new EffectivePermissions(personal, permissions, departments, sites);

    private final User user = new User();

    @BeforeEach
    void setUp() {
        user.setId(9L);
        Role role = new Role();
        role.setPermissions(Set.of(permission(1L, "CAPA_VIEW")));
        user.setRoles(Set.of(role));
        when(sites.findFirstByIsDeletedFalseOrderByIdAsc()).thenReturn(Optional.empty());
        when(permissions.findAllById(any())).thenReturn(List.of(
                permission(1L, "CAPA_VIEW"), permission(2L, "CAPA_REJECT"), permission(3L, "CAPA_DEPT_APPROVAL")));
        when(permissions.findNamesByRolesAndModules(eq(Set.of("HOD")), anyCollection()))
                .thenReturn(Set.of("CAPA_DEPT_APPROVAL"));
    }

    private static Permission permission(Long id, String name) {
        Permission p = new Permission();
        p.setId(id);
        p.setName(name);
        return p;
    }

    private static UserPermission setting(Long id, UserPermission.GrantType type, LocalDateTime expires) {
        UserPermission up = new UserPermission();
        up.setPermissionId(id);
        up.setGrantType(type);
        up.setExpiresAt(expires);
        return up;
    }

    private void headsADepartment() {
        Department d = new Department();
        d.setId(2L);
        d.setName("Production");
        d.setDeptType(DepartmentType.STANDARD);
        when(departments.findAllByHodUserIdAndIsDeletedFalse(9L)).thenReturn(List.of(d));
    }

    @Test
    void headingADepartmentBringsTheHodRolesQmsPermissions() {
        assertThat(effective.of(user)).containsExactly("CAPA_VIEW");
        headsADepartment();
        assertThat(effective.of(user)).containsExactlyInAnyOrder("CAPA_VIEW", "CAPA_DEPT_APPROVAL");
        assertThat(effective.positionsOf(user)).containsExactly(
                new EffectivePermissions.HeldPosition("Head of Production", "HOD"));
    }

    @Test
    void aPersonalSettingAddsAndABlockWinsOverRoleAndPosition() {
        headsADepartment();
        when(personal.findByUserId(9L)).thenReturn(List.of(
                setting(2L, UserPermission.GrantType.GRANT, null),
                setting(1L, UserPermission.GrantType.REVOKE, null),
                setting(3L, UserPermission.GrantType.REVOKE, null)));
        assertThat(effective.of(user)).containsExactly("CAPA_REJECT");
    }

    @Test
    void anEndedSettingNoLongerCounts() {
        when(personal.findByUserId(9L)).thenReturn(List.of(
                setting(2L, UserPermission.GrantType.GRANT, LocalDateTime.now().minusMinutes(1)),
                setting(1L, UserPermission.GrantType.REVOKE, LocalDateTime.now().minusMinutes(1))));
        assertThat(effective.of(user)).containsExactly("CAPA_VIEW");
    }
}
