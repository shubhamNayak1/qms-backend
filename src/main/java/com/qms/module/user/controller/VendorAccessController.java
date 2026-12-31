package com.qms.module.user.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.module.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/** Lets the customer's administrator see, switch off and switch on the BaserasTech support account. */
@RestController
@RequestMapping("/api/v1/admin/vendor-access")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('USER_MANAGE_ROLES') or hasAuthority('USER_UPDATE') or hasRole('SUPER_ADMIN')")
@Tag(name = "BaserasTech support access")
@SecurityRequirement(name = "bearerAuth")
public class VendorAccessController {

    private final UserRepository users;
    private final UserService    service;

    public record VendorAccess(String username, String name, boolean enabled, LocalDateTime lastLoginAt) {}

    @GetMapping
    @Operation(summary = "The BaserasTech support account: is it on, and when was it last used")
    public ResponseEntity<ApiResponse<VendorAccess>> get() {
        User u = account();
        return ApiResponse.ok(new VendorAccess(u.getUsername(), u.getFullName(), Boolean.TRUE.equals(u.getIsActive()), u.getLastLoginAt()));
    }

    @PatchMapping("/enable")
    @Operation(summary = "Let BaserasTech sign in")
    public ResponseEntity<ApiResponse<Void>> enable() {
        service.activateUser(account().getId());
        return ApiResponse.noContent("BaserasTech support access is on");
    }

    @PatchMapping("/disable")
    @Operation(summary = "Stop BaserasTech from signing in; it takes effect at once")
    public ResponseEntity<ApiResponse<Void>> disable() {
        service.deactivateUser(account().getId());
        return ApiResponse.noContent("BaserasTech support access is off");
    }

    private User account() {
        return users.findFirstByIsSystemTrueAndIsDeletedFalseOrderByIdAsc()
                .orElseThrow(() -> AppException.notFound("This installation has no BaserasTech support account."));
    }
}
