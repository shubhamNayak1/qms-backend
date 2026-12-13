package com.qms.module.lms.matrix.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.lms.matrix.entity.RoleRequirement;
import com.qms.module.lms.matrix.entity.UserRequirement;
import com.qms.module.lms.matrix.service.TrainingMatrixService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Phase 3 Block #8 — training matrix endpoints.
 *
 *   GET    /lms/matrix/roles
 *   POST   /lms/matrix/roles                create/update a cell
 *   DELETE /lms/matrix/roles/{id}
 *   POST   /lms/matrix/rebuild/user/{id}    expand roles → per-user rows
 *   POST   /lms/matrix/rebuild/program/{id} SOP revision fan-out
 *   GET    /lms/matrix/users/{id}
 *   POST   /lms/matrix/users/requirements/{id}/complete
 */
@RestController
@RequestMapping("/api/v1/lms/matrix")
@RequiredArgsConstructor
@Tag(name = "LMS · Training matrix")
@SecurityRequirement(name = "bearerAuth")
public class TrainingMatrixController {

    private final TrainingMatrixService service;

    @GetMapping("/roles")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<RoleRequirement>>> listRoles() {
        return ApiResponse.ok(service.listRoleRequirements());
    }

    @PostMapping("/roles")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<RoleRequirement>> saveRoleReq(@RequestBody RoleRequirement req) {
        return ApiResponse.ok(service.saveRoleRequirement(req));
    }

    @DeleteMapping("/roles/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> deleteRoleReq(@PathVariable Long id) {
        service.deleteRoleRequirement(id);
        return ApiResponse.noContent("Requirement removed");
    }

    @PostMapping("/rebuild/user/{userId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Expand the user's roles into per-user requirement rows")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> rebuildUser(@PathVariable Long userId) {
        return ApiResponse.ok(Map.of("createdRows", service.rebuildForUser(userId)));
    }

    @PostMapping("/rebuild/program/{programId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Fan out after an SOP revision — fresh rows for every role-holder")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> rebuildProgram(@PathVariable Long programId) {
        return ApiResponse.ok(Map.of("createdRows", service.rebuildForProgram(programId)));
    }

    @GetMapping("/users/{userId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<UserRequirement>>> listForUser(@PathVariable Long userId) {
        return ApiResponse.ok(service.listUserRequirements(userId));
    }

    @PostMapping("/users/requirements/{id}/complete")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<UserRequirement>> complete(@PathVariable Long id) {
        return ApiResponse.ok(service.markCompleted(id));
    }
}
