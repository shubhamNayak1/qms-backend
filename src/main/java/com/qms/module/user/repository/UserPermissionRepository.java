package com.qms.module.user.repository;

import com.qms.module.user.entity.UserPermission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface UserPermissionRepository
        extends JpaRepository<UserPermission, UserPermission.PK> {

    List<UserPermission> findByUserId(Long userId);

    List<UserPermission> findByUserIdAndGrantType(Long userId, UserPermission.GrantType grantType);

    List<UserPermission> findByUserIdIn(List<Long> userIds);

    /** One thing that decides what a person may do besides their roles. */
    interface Right {
        Long getUserId();
        /** HEAD, OWN or SITE for a place in the organisation; GRANT or REVOKE for a personal setting. */
        String getKind();
        /** Name of the department or site, or of the permission. */
        String getName();
        String getDeptType();
        /** Area of the permission, for a personal setting. */
        String getModule();
        java.time.LocalDateTime getExpiresAt();
    }

    /**
     * Departments they head, their own department, the site they head and their
     * personal permission settings, in one read. It runs on every request.
     */
    @org.springframework.data.jpa.repository.Query(nativeQuery = true, value = """
            SELECT d.hod_user_id AS "userId", 'HEAD' AS "kind", d.name AS "name", d.dept_type AS "deptType",
                   NULL AS "module",
                   CAST(NULL AS timestamp) AS "expiresAt"
              FROM departments d WHERE d.hod_user_id IN (:ids) AND NOT d.is_deleted
            UNION ALL
            SELECT u.id, 'OWN', d.name, d.dept_type, NULL, NULL
              FROM users u JOIN departments d ON d.id = u.department_id
             WHERE u.id IN (:ids) AND NOT d.is_deleted
            UNION ALL
            SELECT s.head_user_id, 'SITE', s.name, NULL, NULL, NULL
              FROM sites s
             WHERE s.id = (SELECT MIN(f.id) FROM sites f WHERE NOT f.is_deleted) AND s.head_user_id IN (:ids)
            UNION ALL
            SELECT p.user_id, p.grant_type, n.name, NULL, n.module, p.expires_at
              FROM user_permissions p JOIN permissions n ON n.id = p.permission_id
             WHERE p.user_id IN (:ids)
            ORDER BY 2, 3
            """)
    List<Right> findRights(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);
}
