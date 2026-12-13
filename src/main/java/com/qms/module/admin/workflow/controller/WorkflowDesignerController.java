package com.qms.module.admin.workflow.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.workflow.entity.WorkflowDefinition;
import com.qms.module.admin.workflow.entity.WorkflowTransition;
import com.qms.module.admin.workflow.service.WorkflowDesignerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/workflows")
@RequiredArgsConstructor
@Tag(name = "Admin · Workflow designer")
@SecurityRequirement(name = "bearerAuth")
public class WorkflowDesignerController {

    private final WorkflowDesignerService service;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<List<WorkflowDefinition>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping("/drafts")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Draft a new version for a record type. Auto-increments version.")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> draft(@RequestBody WorkflowDefinition req) {
        return ApiResponse.created("Draft created", service.createDraft(req));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Activate this version. Deactivates the previous active row for the same record type.")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> activate(@PathVariable Long id) {
        return ApiResponse.ok(service.activate(id));
    }

    @GetMapping("/{id}/transitions")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<List<WorkflowTransition>>> transitions(@PathVariable Long id) {
        return ApiResponse.ok(service.transitions(id));
    }

    @PostMapping("/{id}/transitions")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<WorkflowTransition>> saveTransition(@PathVariable("id") Long definitionId,
                                                                            @RequestBody WorkflowTransition req) {
        return ApiResponse.ok(service.saveTransition(definitionId, req));
    }

    @DeleteMapping("/transitions/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteTransition(@PathVariable Long id) {
        service.deleteTransition(id);
        return ApiResponse.noContent("Transition removed");
    }

    @GetMapping("/active/{recordType}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Read-only: the active definition for a record type, if any")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> active(@PathVariable String recordType) {
        return ApiResponse.ok(service.activeFor(recordType).orElse(null));
    }
}
