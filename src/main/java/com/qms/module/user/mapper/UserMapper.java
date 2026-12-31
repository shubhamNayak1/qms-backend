package com.qms.module.user.mapper;

import org.springframework.beans.factory.annotation.Autowired;
import java.util.LinkedHashSet;
import com.qms.common.product.Products;
import com.qms.module.user.dto.response.PermissionResponse;
import com.qms.module.user.dto.response.RoleResponse;
import com.qms.module.user.dto.response.UserResponse;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import org.mapstruct.*;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * MapStruct mapper — translates JPA entities to response DTOs.
 *
 * Notes:
 *  - componentModel = "spring" → registered as a Spring bean; inject with @Autowired / constructor
 *  - unmappedTargetPolicy = IGNORE → no compile error for fields not in the entity (e.g. userCount)
 *  - fullName and permissions are computed via @AfterMapping
 */
@Mapper(
    componentModel = "spring",
    unmappedTargetPolicy = ReportingPolicy.IGNORE,
    nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE
)
public abstract class UserMapper {

    @Autowired
    protected Products products;

    // ─── Permission ─────────────────────────────────────────

    @Mapping(target = "id",          source = "id")
    @Mapping(target = "name",        source = "name")
    @Mapping(target = "displayName", source = "displayName")
    @Mapping(target = "module",      source = "module")
    @Mapping(target = "description", source = "description")
    @Mapping(target = "createdAt",   source = "createdAt")
    @Mapping(target = "createdBy",   source = "createdBy")
    public abstract PermissionResponse toPermissionResponse(Permission permission);

    /** Without the permissions of products this installation does not have. */
    Set<PermissionResponse> toPermissionResponses(Set<Permission> permissions) {
        return permissions == null ? null : permissions.stream().filter(this::isHere).map(this::toPermissionResponse)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private boolean isHere(Permission p) { return products == null || products.allowsPermission(p.getModule(), p.getName()); }

    // ─── Role ───────────────────────────────────────────────

    @Mapping(target = "id",          source = "id")
    @Mapping(target = "name",        source = "name")
    @Mapping(target = "displayName", source = "displayName")
    @Mapping(target = "description", source = "description")
    @Mapping(target = "isSystemRole",source = "isSystemRole")
    @Mapping(target = "permissions", source = "permissions")
    @Mapping(target = "createdAt",   source = "createdAt")
    @Mapping(target = "updatedAt",   source = "updatedAt")
    @Mapping(target = "createdBy",   source = "createdBy")
    @Mapping(target = "userCount",   ignore = true)  // populated by service
    public abstract RoleResponse toRoleResponse(Role role);

    // ─── User ───────────────────────────────────────────────

    @Mapping(target = "id",                source = "id")
    @Mapping(target = "username",          source = "username")
    @Mapping(target = "email",             source = "email")
    @Mapping(target = "firstName",         source = "firstName")
    @Mapping(target = "lastName",          source = "lastName")
    @Mapping(target = "initials",          source = "initials")
    @Mapping(target = "phone",             source = "phone")
    @Mapping(target = "joiningDate",       source = "joiningDate")
    @Mapping(target = "department",        source = "department")
    @Mapping(target = "departmentId",      source = "departmentId")
    @Mapping(target = "isDeptReviewer",    source = "isDeptReviewer")
    @Mapping(target = "isQaReviewer",      source = "isQaReviewer")
    @Mapping(target = "designation",       source = "designation")
    @Mapping(target = "employeeId",        source = "employeeId")
    @Mapping(target = "profilePictureUrl", source = "profilePictureUrl")
    @Mapping(target = "isActive",          source = "isActive")
    @Mapping(target = "isEmailVerified",   source = "isEmailVerified")
    @Mapping(target = "roles",             source = "roles")
    @Mapping(target = "lastLoginAt",       source = "lastLoginAt")
    @Mapping(target = "lockedUntil",       source = "lockedUntil")
    @Mapping(target = "failedLoginAttempts", source = "failedLoginAttempts")
    @Mapping(target = "passwordChangedAt", source = "passwordChangedAt")
    @Mapping(target = "createdAt",         source = "createdAt")
    @Mapping(target = "updatedAt",         source = "updatedAt")
    @Mapping(target = "createdBy",         source = "createdBy")
    @Mapping(target = "fullName",         ignore = true)  // set in @AfterMapping
    @Mapping(target = "permissions",      ignore = true)  // set in @AfterMapping
    @Mapping(target = "departmentName",   ignore = true)  // resolved in service
    @Mapping(target = "hasActiveLicense", ignore = true)  // resolved in service
    @Mapping(target = "licenseCode",      ignore = true)  // resolved in service
    public abstract UserResponse toUserResponse(User user);

    @AfterMapping
    void enrichUserResponse(User user, @MappingTarget UserResponse.UserResponseBuilder resp) {
        // Computed full name
        resp.fullName(user.getFullName());

        // Flat set of all permission names across all roles
        Set<String> perms = user.getRoles().stream()
                .flatMap(r -> r.getPermissions().stream())
                .filter(this::isHere)
                .map(Permission::getName)
                .collect(Collectors.toSet());
        resp.permissions(perms);

        // Disabled flag
        resp.disabled(Boolean.TRUE.equals(user.getIsDeleted()));
    }

    @AfterMapping
    void enrichRoleResponse(Role role, @MappingTarget RoleResponse.RoleResponseBuilder resp) {
        resp.disabled(Boolean.TRUE.equals(role.getIsDeleted()));
    }

    @AfterMapping
    void enrichPermissionResponse(Permission permission, @MappingTarget PermissionResponse.PermissionResponseBuilder resp) {
        resp.disabled(Boolean.TRUE.equals(permission.getIsDeleted()));
    }
}
