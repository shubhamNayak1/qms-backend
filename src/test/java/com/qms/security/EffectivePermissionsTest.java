package com.qms.security;

import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.PermissionRepository;
import com.qms.module.user.repository.UserPermissionRepository;
import com.qms.module.user.repository.UserPermissionRepository.Right;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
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
    private final List<Right> rights = new ArrayList<>();
    private final EffectivePermissions effective = new EffectivePermissions(personal, permissions, new com.qms.common.product.Products("DMS,LMS,QMS"));

    private final User user = new User();

    @BeforeEach
    void setUp() {
        user.setId(9L);
        Role role = new Role();
        role.setPermissions(Set.of(permission(1L, "CAPA_VIEW")));
        user.setRoles(Set.of(role));
        when(personal.findRights(Set.of(9L))).thenReturn(rights);
        when(permissions.findNamesByRolesAndModules(eq(Set.of("HOD")), anyCollection()))
                .thenReturn(Set.of("CAPA_DEPT_APPROVAL"));
    }

    private static Permission permission(Long id, String name) {
        Permission p = new Permission();
        p.setId(id);
        p.setName(name);
        return p;
    }

    private void has(String kind, String name, String deptType, LocalDateTime expires) {
        Right r = mock(Right.class);
        when(r.getKind()).thenReturn(kind);
        when(r.getName()).thenReturn(name);
        when(r.getDeptType()).thenReturn(deptType);
        when(r.getExpiresAt()).thenReturn(expires);
        rights.add(r);
    }

    private void headsADepartment() {
        has("HEAD", "Production", "STANDARD", null);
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
        has("GRANT", "CAPA_REJECT", null, null);
        has("REVOKE", "CAPA_VIEW", null, null);
        has("REVOKE", "CAPA_DEPT_APPROVAL", null, null);
        assertThat(effective.of(user)).containsExactly("CAPA_REJECT");
    }

    @Test
    void everyPositionBringsItsRole() {
        user.setIsDeptReviewer(true);
        user.setIsQaReviewer(true);
        has("HEAD", "Quality", "QA", null);
        has("OWN", "Quality", "QA", null);
        has("SITE", "Plant", null, null);
        assertThat(effective.positionsOf(user)).extracting(EffectivePermissions.HeldPosition::roleName)
                .containsExactly("HOD", "QA_HEAD", "REVIEWER", "QA", "SITE_HEAD");
    }

    @Test
    void anEndedSettingNoLongerCounts() {
        has("GRANT", "CAPA_REJECT", null, LocalDateTime.now().minusMinutes(1));
        has("REVOKE", "CAPA_VIEW", null, LocalDateTime.now().minusMinutes(1));
        assertThat(effective.of(user)).containsExactly("CAPA_VIEW");
    }
}
