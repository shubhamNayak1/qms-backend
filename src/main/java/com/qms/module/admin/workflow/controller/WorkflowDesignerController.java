package com.qms.module.admin.workflow.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.admin.workflow.entity.WorkflowDefinition;
import com.qms.module.admin.workflow.entity.WorkflowTransition;
import com.qms.module.admin.workflow.service.CurrentWorkflowService;
import com.qms.module.admin.workflow.service.WorkflowDesignerService;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.common.workflow.WorkflowRuleResolver;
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
    private final WorkflowRuleResolver    rules;
    private final CurrentWorkflowService  currentWorkflow;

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

    @GetMapping("/current/{recordType}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "The whole workflow that is live for a record type: every stage and its moves, "
                       + "from the active version or the built-in flow.")
    public ResponseEntity<ApiResponse<CurrentWorkflowService.CurrentWorkflow>> current(@PathVariable String recordType) {
        return ApiResponse.ok(currentWorkflow.current(recordType));
    }

    @PostMapping("/drafts")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Draft a new version as a copy of the live workflow. Auto-increments version.")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> draft(@RequestBody WorkflowDefinition req) {
        return ApiResponse.created("Draft created", currentWorkflow.draftFromCurrent(req));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Activate this version. Deactivates the previous active row for the same "
                       + "record type. Requires signaturePassword + reason (Part-11 attestation).")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> activate(
            @PathVariable Long id,
            @RequestParam String signaturePassword,
            @RequestParam String reason) {
        return ApiResponse.ok(service.activate(id, signaturePassword, reason));
    }

    @PostMapping("/current/{recordType}/use-built-in")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Switch off the active version so the built-in workflow applies again. "
                       + "Requires signaturePassword + reason (Part-11 attestation).")
    public ResponseEntity<ApiResponse<Void>> useBuiltIn(
            @PathVariable String recordType,
            @RequestParam String signaturePassword,
            @RequestParam String reason) {
        service.useBuiltIn(recordType, signaturePassword, reason);
        return ApiResponse.ok("Built-in workflow is in use", null);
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

    @GetMapping("/{id}/fields")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "The form of every step in this version: which fields show and which are required.")
    public ResponseEntity<ApiResponse<java.util.Map<String, List<WorkflowDesignerService.StageField>>>> fields(
            @PathVariable Long id) {
        return ApiResponse.ok(service.fields(id));
    }

    @PutMapping("/{id}/fields")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Show, hide or require one non-mandatory field on a step. Drafts only.")
    public ResponseEntity<ApiResponse<Void>> saveField(@PathVariable Long id,
                                                       @RequestBody WorkflowDesignerService.FieldSetting req) {
        service.saveField(id, req);
        return ApiResponse.ok("Field setting saved", null);
    }

    /** Transitions are never deleted. */
    @PatchMapping("/transitions/{id}/disable")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> disableTransition(@PathVariable Long id) {
        service.disableTransition(id);
        return ApiResponse.ok("Transition disabled", null);
    }

    @PatchMapping("/transitions/{id}/enable")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> enableTransition(@PathVariable Long id) {
        service.enableTransition(id);
        return ApiResponse.ok("Transition enabled", null);
    }

    @GetMapping("/active/{recordType}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Read-only: the active definition for a record type, if any")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> active(@PathVariable String recordType) {
        return ApiResponse.ok(service.activeFor(recordType).orElse(null));
    }

    public record EffectiveRule(
            String source,                      // STORE or HARDCODED
            String recordType,
            String fromStatus,
            java.util.Set<String> allowedNext,
            String primaryForward) {}

    @GetMapping("/effective/{recordType}/{fromStatus}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Shows which rule source (STORE vs HARDCODED) is live for a (recordType, fromStatus) and what it permits.")
    public ResponseEntity<ApiResponse<EffectiveRule>> effective(@PathVariable String recordType,
                                                                  @PathVariable String fromStatus) {
        QmsRecordType type = QmsRecordType.valueOf(recordType);
        QmsStatus     from = QmsStatus.valueOf(fromStatus);
        return ApiResponse.ok(new EffectiveRule(
                rules.effectiveSource(type, from).name(),
                type.name(),
                from.name(),
                rules.allowedFrom(type, from).stream().map(Enum::name)
                     .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new)),
                rules.primaryApprovalTarget(type, from).map(Enum::name).orElse(null)
        ));
    }
}
