package com.qms.module.lms.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.lms.dto.request.ClassroomRequest;
import com.qms.module.lms.dto.response.ClassroomResponse;
import com.qms.module.lms.service.ClassroomService;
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
 * Phase 4 Stage 8D — classroom (training-room) CRUD (TM-6 / TM-21).
 */
@RestController
@RequestMapping("/api/v1/lms/classrooms")
@RequiredArgsConstructor
@Tag(name = "LMS — Classrooms", description = "Training rooms / venues with capacity")
@SecurityRequirement(name = "bearerAuth")
public class ClassroomController {

    private final ClassroomService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List classrooms (active by default; pass activeOnly=false for all)")
    public ResponseEntity<ApiResponse<List<ClassroomResponse>>> list(
            @RequestParam(value = "activeOnly", defaultValue = "true") boolean activeOnly) {
        return ApiResponse.ok(service.listAll(activeOnly));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get one classroom")
    public ResponseEntity<ApiResponse<ClassroomResponse>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.getById(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER')")
    @Operation(summary = "Create a classroom")
    public ResponseEntity<ApiResponse<ClassroomResponse>> create(@Valid @RequestBody ClassroomRequest req) {
        return ApiResponse.created("Classroom created", service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER')")
    @Operation(summary = "Update a classroom")
    public ResponseEntity<ApiResponse<ClassroomResponse>> update(
            @PathVariable Long id, @Valid @RequestBody ClassroomRequest req) {
        return ApiResponse.ok("Classroom updated", service.update(id, req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER')")
    @Operation(summary = "Retire a classroom (soft — isActive=false)")
    public ResponseEntity<ApiResponse<Void>> retire(@PathVariable Long id) {
        service.retire(id);
        return ApiResponse.ok("Classroom retired", null);
    }
}
