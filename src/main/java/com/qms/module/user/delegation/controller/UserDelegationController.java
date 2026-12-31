package com.qms.module.user.delegation.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.delegation.entity.UserDelegation;
import com.qms.module.user.delegation.entity.UserDelegation.Scope;
import com.qms.module.user.delegation.service.UserDelegationService;
import com.qms.module.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/user/delegations")
@RequiredArgsConstructor
@Tag(name = "User · Delegations (Out-of-Office)")
@SecurityRequirement(name = "bearerAuth")
public class UserDelegationController {

    private final UserDelegationService service;
    private final OrgSecurityService    orgSecurity;
    private final UserRepository        users;

    @GetMapping("/mine/outgoing")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<UserDelegation>>> myOutgoing() {
        Long me = orgSecurity.currentUser().map(u -> u.getId())
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        return ApiResponse.ok(service.listOutgoing(me));
    }

    /** Names to choose from and to show; every user may delegate, not only those who manage users. */
    @GetMapping("/people")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Person>>> people() {
        return ApiResponse.ok(users.findAllByIsSystemFalseAndIsDeletedFalse().stream()
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .map(u -> new Person(u.getId(), u.getFullName(), u.getUsername(), u.getDepartment()))
                .sorted(Comparator.comparing(Person::fullName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList());
    }

    public record Person(Long id, String fullName, String username, String department) {}

    @GetMapping("/mine/incoming")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<UserDelegation>>> myIncoming() {
        Long me = orgSecurity.currentUser().map(u -> u.getId())
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        return ApiResponse.ok(service.listIncoming(me));
    }

    @GetMapping("/active-for/{grantorId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "Resolve who is currently acting for the given grantor at a scope")
    public ResponseEntity<ApiResponse<Optional<Long>>> active(
            @PathVariable Long grantorId,
            @RequestParam(defaultValue = "ALL") Scope scope) {
        return ApiResponse.ok(service.activeDelegateFor(grantorId, scope));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Create a delegation on behalf of the signed-in user")
    public ResponseEntity<ApiResponse<UserDelegation>> create(@RequestBody UserDelegation req) {
        return ApiResponse.created("Delegation created", service.create(req));
    }

    @PostMapping("/{id}/revoke")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<UserDelegation>> revoke(@PathVariable Long id) {
        return ApiResponse.ok("Delegation revoked", service.revoke(id));
    }
}
