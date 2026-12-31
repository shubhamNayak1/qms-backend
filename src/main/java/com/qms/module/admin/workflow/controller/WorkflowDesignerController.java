package com.qms.module.admin.workflow.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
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
@PartOf(Product.QMS)
public class WorkflowDesignerController {

    private final WorkflowDesignerService service;
    private final WorkflowRuleResolver    rules;
    private final CurrentWorkflowService  currentWorkflow;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<List<WorkflowDefinition>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @GetMapping("/current/{recordType}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "The whole workflow that is live for a record type: every stage and its moves, "
                       + "from the active version or the built-in flow.")
    public ResponseEntity<ApiResponse<CurrentWorkflowService.CurrentWorkflow>> current(@PathVariable String recordType) {
        return ApiResponse.ok(currentWorkflow.current(recordType));
    }

    @PostMapping("/drafts")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Save a draft with all its changes in one call. Without an id it creates the next "
                       + "version as a copy of the live workflow first. All changes are saved, or none.")
    public ResponseEntity<ApiResponse<CurrentWorkflowService.SavedDraft>> saveDraft(
            @RequestBody CurrentWorkflowService.DraftRequest req) {
        return ApiResponse.ok("Draft saved", currentWorkflow.saveDraft(req));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Activate this version. Deactivates the previous active row for the same "
                       + "record type. Requires signaturePassword + reason (Part-11 attestation).")
    public ResponseEntity<ApiResponse<WorkflowDefinition>> activate(
            @PathVariable Long id,
            @RequestParam String signaturePassword,
            @RequestParam String reason) {
        return ApiResponse.ok(service.activate(id, signaturePassword, reason));
    }

    @PostMapping("/current/{recordType}/use-built-in")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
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
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<List<WorkflowTransition>>> transitions(@PathVariable Long id) {
        return ApiResponse.ok(service.transitions(id));
    }

    @GetMapping("/{id}/fields")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "The form of every step in this version: which fields show and which are required.")
    public ResponseEntity<ApiResponse<java.util.Map<String, List<WorkflowDesignerService.StageField>>>> fields(
            @PathVariable Long id) {
        return ApiResponse.ok(service.fields(id));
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
