package com.qms.module.user.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.user.dto.request.UserGroupMemberRequest;
import com.qms.module.user.dto.request.UserGroupRequest;
import com.qms.module.user.dto.response.UserGroupResponse;
import com.qms.module.user.service.UserGroupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Phase 4 Stage 8I — User group (CFT) CRUD + membership endpoints.
 */
@RestController
@RequestMapping("/api/v1/user-groups")
@RequiredArgsConstructor
@Tag(name = "Admin — User Groups", description = "Cross-Functional Teams / ad-hoc user groups")
@SecurityRequirement(name = "bearerAuth")
public class UserGroupController {

    private final UserGroupService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List user groups (active by default)")
    public ResponseEntity<ApiResponse<List<UserGroupResponse>>> list(
            @RequestParam(value = "activeOnly", defaultValue = "true") boolean activeOnly) {
        return ApiResponse.ok(service.list(activeOnly));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get one user group with its members")
    public ResponseEntity<ApiResponse<UserGroupResponse>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.getById(id));
    }

    @GetMapping("/for-user/{userId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active groups the given user belongs to")
    public ResponseEntity<ApiResponse<List<UserGroupResponse>>> forUser(@PathVariable Long userId) {
        return ApiResponse.ok(service.listForUser(userId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','HR_MANAGER','QA_MANAGER')")
    @Operation(summary = "Create a user group")
    public ResponseEntity<ApiResponse<UserGroupResponse>> create(@Valid @RequestBody UserGroupRequest req) {
        return ApiResponse.created("User group created", service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','HR_MANAGER','QA_MANAGER')")
    @Operation(summary = "Update a user group")
    public ResponseEntity<ApiResponse<UserGroupResponse>> update(
            @PathVariable Long id, @Valid @RequestBody UserGroupRequest req) {
        return ApiResponse.ok("User group updated", service.update(id, req));
    }

    /** Groups are never deleted. */
    @PatchMapping("/{id}/disable")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','HR_MANAGER','QA_MANAGER')")
    @Operation(summary = "Disable (retire) a user group; members are kept")
    public ResponseEntity<ApiResponse<Void>> retire(@PathVariable Long id) {
        service.retire(id);
        return ApiResponse.ok("User group disabled", null);
    }

    @PatchMapping("/{id}/enable")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','HR_MANAGER','QA_MANAGER')")
    @Operation(summary = "Enable a disabled user group")
    public ResponseEntity<ApiResponse<Void>> enable(@PathVariable Long id) {
        service.enable(id);
        return ApiResponse.ok("User group enabled", null);
    }

    @PostMapping("/{id}/members")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','HR_MANAGER','QA_MANAGER')")
    @Operation(summary = "Add a member (MEMBER / LEAD); re-adding updates the role idempotently")
    public ResponseEntity<ApiResponse<UserGroupResponse>> addMember(
            @PathVariable Long id, @Valid @RequestBody UserGroupMemberRequest req) {
        return ApiResponse.ok("Member added", service.addMember(id, req));
    }

    /** Memberships are ended, never deleted: the row keeps who left and when. */
    @PostMapping("/{id}/members/{userId}/remove")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','HR_MANAGER','QA_MANAGER')")
    @Operation(summary = "Remove a member (ends the membership; history kept)")
    public ResponseEntity<ApiResponse<UserGroupResponse>> removeMember(
            @PathVariable Long id, @PathVariable Long userId) {
        return ApiResponse.ok("Member removed", service.removeMember(id, userId));
    }
}
