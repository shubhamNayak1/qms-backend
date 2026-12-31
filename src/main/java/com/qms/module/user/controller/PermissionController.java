package com.qms.module.user.controller;

import com.qms.common.response.ApiResponse;
import com.qms.common.response.PageResponse;
import com.qms.module.user.dto.request.CreatePermissionRequest;
import com.qms.module.user.dto.response.PermissionResponse;
import com.qms.module.user.service.PermissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/permissions")
@RequiredArgsConstructor
@Tag(name = "Permission Management",
     description = "Registry of fine-grained permissions assigned to roles")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAuthority('PERM_VIEW') or hasRole('SUPER_ADMIN')")   // Phase-2: class-level VIEW; writes override to PERM_MANAGE.
public class PermissionController {

    private final PermissionService permissionService;
    private final com.qms.module.user.repository.UserRepository users;
    private final com.qms.security.EffectivePermissions effectivePermissions;

    // ─────────────────────────────────────────────────────────
    // GET /api/v1/permissions
    // ─────────────────────────────────────────────────────────
    @GetMapping
    @Operation(summary = "List all permissions (paginated)",
               description = "Filter by module name (USER, CAPA, DMS, LMS, REPORT) and/or search term.")
    public ResponseEntity<ApiResponse<PageResponse<PermissionResponse>>> getAll(
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "50") int size) {
        return ApiResponse.ok(permissionService.getAll(module, search, page, size));
    }

    // ─────────────────────────────────────────────────────────
    // GET /api/v1/permissions/all
    // ─────────────────────────────────────────────────────────
    @GetMapping("/all")
    @Operation(summary = "Get all permissions as a flat list (for role assignment UI)")
    public ResponseEntity<ApiResponse<List<PermissionResponse>>> getAllFlat() {
        return ApiResponse.ok(permissionService.getAllFlat());
    }

    // ─────────────────────────────────────────────────────────
    // GET /api/v1/permissions/positions
    // ─────────────────────────────────────────────────────────
    @GetMapping("/positions")
    @Operation(summary = "Positions (department head, reviewer, Head QA …) per user, with the role whose QMS permissions each one brings")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<java.util.Map<Long, List<com.qms.security.EffectivePermissions.HeldPosition>>>> positions() {
        java.util.Map<Long, List<com.qms.security.EffectivePermissions.HeldPosition>> out = new java.util.HashMap<>();
        users.findAllByIsSystemFalseAndIsDeletedFalse().forEach(u -> {
            var held = effectivePermissions.positionsOf(u);
            if (!held.isEmpty()) out.put(u.getId(), held);
        });
        return ApiResponse.ok(out);
    }

    // ─────────────────────────────────────────────────────────
    // GET /api/v1/permissions/{id}
    // ─────────────────────────────────────────────────────────
    @GetMapping("/{id}")
    @Operation(summary = "Get permission by ID")
    public ResponseEntity<ApiResponse<PermissionResponse>> getById(@PathVariable Long id) {
        return ApiResponse.ok(permissionService.getById(id));
    }

    // ─────────────────────────────────────────────────────────
    // POST /api/v1/permissions
    // ─────────────────────────────────────────────────────────
    @PostMapping
    @Operation(summary = "Create a new permission",
               description = "Name must be UPPER_SNAKE_CASE, e.g. CAPA_APPROVE, USER_CREATE.")
    public ResponseEntity<ApiResponse<PermissionResponse>> create(
            @Valid @RequestBody CreatePermissionRequest request) {
        return ApiResponse.created("Permission created successfully",
                permissionService.create(request));
    }

    // ─────────────────────────────────────────────────────────
    // PUT /api/v1/permissions/{id}
    // ─────────────────────────────────────────────────────────
    @PutMapping("/{id}")
    @Operation(summary = "Update permission metadata")
    public ResponseEntity<ApiResponse<PermissionResponse>> update(
            @PathVariable Long id,
            @Valid @RequestBody CreatePermissionRequest request) {
        return ApiResponse.ok("Permission updated successfully",
                permissionService.update(id, request));
    }

    // ─────────────────────────────────────────────────────────
    // DELETE /api/v1/permissions/{id}
}
