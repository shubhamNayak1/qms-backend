package com.qms.module.user.controller;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.audit.service.AuditLogService;
import com.qms.module.org.entity.Department;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.license.service.LicenseService;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.UserPrincipal;
import com.qms.security.testas.TestAs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The people the support account can test as, and the notes of when it did. See {@link TestAs}. */
@RestController
@RequestMapping("/api/v1/auth/test-as")
@RequiredArgsConstructor
@PreAuthorize("@testAs.mayUse()")
@Tag(name = "Test as another user")
@SecurityRequirement(name = "bearerAuth")
public class TestAsController {

    private final UserRepository       users;
    private final DepartmentRepository departments;
    private final LicenseService       licences;
    private final AuditLogService      audit;

    /** @param blocked why this person could not sign in either; null when they could */
    public record Person(String username, String name, List<String> roles, String department, String blocked) {}

    @GetMapping
    @Transactional
    @Operation(summary = "Everybody the support account can test as")
    public ResponseEntity<ApiResponse<List<Person>>> people() {
        Map<Long, String> names = departments.findAll().stream().collect(Collectors.toMap(Department::getId, Department::getName));
        return ApiResponse.ok(users.findAllByIsSystemFalseAndIsDeletedFalse().stream()
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .map(u -> new Person(u.getUsername(), u.getFullName(),
                        u.getRoles().stream().map(Role::getName).sorted().toList(),
                        u.getDepartmentId() == null ? u.getDepartment() : names.get(u.getDepartmentId()), blocked(u)))
                .sorted(Comparator.comparing(Person::name, String.CASE_INSENSITIVE_ORDER))
                .toList());
    }

    @PostMapping("/start")
    @Transactional
    @Operation(summary = "Starts testing as the person named in the X-Test-As header")
    public ResponseEntity<ApiResponse<Void>> start(@AuthenticationPrincipal UserPrincipal me) {
        if (me.getTestedBy() == null) throw AppException.badRequest("Choose the person to test as.");
        String why = blocked(users.findByIdAndIsDeletedFalse(me.getId()).orElseThrow(() -> AppException.notFound("User", me.getId())));
        if (why != null) throw AppException.forbidden(me.getFullName() + " can't be tested: " + why + ".");
        note(me, "Testing as this user started");
        return ApiResponse.noContent("Testing as " + me.getFullName());
    }

    @PostMapping("/stop")
    @Operation(summary = "Notes that testing as this person is over")
    public ResponseEntity<ApiResponse<Void>> stop(@AuthenticationPrincipal UserPrincipal me) {
        if (me.getTestedBy() != null) note(me, "Testing as this user ended");
        return ApiResponse.noContent("Back to the support account");
    }

    private void note(UserPrincipal me, String what) {
        audit.record().action(AuditAction.SYSTEM_EVENT).module(AuditModule.AUTH).entity("User", me.getId()).description(what).save();
    }

    private String blocked(User u) {
        return u.isAccountLocked() ? "the account is locked"
                : !licences.userHasActiveLicense(u.getId()) ? "no active licence" : null;
    }
}
