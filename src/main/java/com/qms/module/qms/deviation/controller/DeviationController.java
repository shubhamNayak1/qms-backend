package com.qms.module.qms.deviation.controller;

import com.qms.module.qms.common.dto.request.WorkflowActionRequest;
import com.qms.module.qms.common.workflow.QmsSignatureContext;
import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.common.response.ApiResponse;
import com.qms.common.response.PageResponse;
import com.qms.module.qms.common.dto.request.WorkflowRequest;
import com.qms.module.qms.deviation.dto.request.DeviationRequest;
import com.qms.module.qms.deviation.dto.response.DeviationResponse;
import com.qms.module.qms.deviation.service.DeviationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.export.GenericQmsPdfReportService;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/qms/deviations")
@RequiredArgsConstructor
@Tag(name = "Deviation", description = "Deviation management — planned and unplanned")
@SecurityRequirement(name = "bearerAuth")
public class DeviationController {

    private final DeviationService deviationService;
    private final GenericQmsPdfReportService pdfReportService;


    @GetMapping(value = "/{id}/report.pdf", produces = "application/pdf")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Download the Deviation record as a PDF report")
    public ResponseEntity<byte[]> reportPdf(@PathVariable Long id) {
        DeviationResponse dev = deviationService.getById(id);
        Map<String, String> extras = new LinkedHashMap<>();
        extras.put("Deviation Type", dev.getDeviationType());
        extras.put("Product / Batch", dev.getProductBatch());
        extras.put("Process Area", dev.getProcessArea());
        extras.put("Impact Assessment", dev.getImpactAssessment());
        extras.put("CAPA Required", Boolean.TRUE.equals(dev.getCapaRequired()) ? "Yes" : "No");
        extras.put("Linked CAPA", dev.getLinkedCapaNumber());
        byte[] pdf = pdfReportService.render(dev, "Deviation", QmsRecordType.DEVIATION, extras);
        String filename = "Deviation-" + (dev.getRecordNumber() != null
                ? dev.getRecordNumber().replaceAll("[^A-Za-z0-9_-]", "_")
                : String.valueOf(id)) + ".pdf";
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .header("Content-Type", "application/pdf")
                .body(pdf);
    }

        @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<PageResponse<DeviationResponse>>> search(
            @RequestParam(required = false) QmsStatus status,
            @RequestParam(required = false) Priority  priority,
            @RequestParam(required = false) Long      assignedTo,
            @RequestParam(required = false) String    department,
            @RequestParam(required = false) String    deviationType,
            @RequestParam(required = false) String    search,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(deviationService.search(status, priority, assignedTo, department, deviationType, search, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> getById(@PathVariable Long id) {
        return ApiResponse.ok(deviationService.getById(id));
    }

        @PostMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Report a new deviation")
    public ResponseEntity<ApiResponse<DeviationResponse>> create(@Valid @RequestBody DeviationRequest req) {
        return ApiResponse.created("Deviation created", deviationService.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> update(@PathVariable Long id, @Valid @RequestBody DeviationRequest req) {
        return ApiResponse.ok("Deviation updated", deviationService.update(id, req));
    }

    @PostMapping("/{id}/transition")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> transition(@PathVariable Long id, @Valid @RequestBody WorkflowRequest req) {
        return ApiResponse.ok("Status updated", deviationService.transition(id, req));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> submit(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "SUBMIT", () -> ApiResponse.ok("Submitted for approval", deviationService.submit(id, remark)));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> approve(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "APPROVE", () -> ApiResponse.ok("Deviation approved", deviationService.approve(id, remark)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> reject(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "REJECT", () -> ApiResponse.ok("Deviation rejected", deviationService.reject(id, remark)));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> close(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "CLOSE", () -> ApiResponse.ok("Deviation closed", deviationService.close(id, remark)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> cancel(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "CANCEL", () -> ApiResponse.ok("Deviation cancelled", deviationService.cancel(id, remark)));
    }

    @PostMapping("/{id}/reopen")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DeviationResponse>> reopen(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestParam(required = false, name = "signaturePassword") String signaturePassword,
            @RequestBody(required = false) WorkflowActionRequest body) {
        return ApiResponse.ok("Deviation reopened",
                deviationService.reopen(id, WorkflowActionRequest.commentOf(body, comment), WorkflowActionRequest.passwordOf(body, signaturePassword)));
    }

    /**
     * Phase 4 Stage 7G — complete one investigation phase.
     * {@code phase} is PROBLEM / CONTAIN / ANALYSE / ACT.
     */
    @PostMapping("/{id}/investigation/complete")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Complete one investigation phase (PROBLEM/CONTAIN/ANALYSE/ACT); auto-advances invCurrentPhase")
    public ResponseEntity<ApiResponse<DeviationResponse>> completeInvestigationPhase(
            @PathVariable Long id,
            @RequestParam String phase,
            @RequestParam String narrative) {
        return ApiResponse.ok("Investigation phase completed",
                deviationService.completeInvestigationPhase(id, phase, narrative));
    }

    /**
     * Phase 4 Stage 7D — repeat-record candidate finder.
     *
     * Returns prior Deviations matching this one on either product batch
     * or process area. UI shows these when the HOD is about to flag the
     * record as a repeat.
     */
    @GetMapping("/{id}/repeat-candidates")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List prior Deviations that may be the recurrence parent")
    public ResponseEntity<ApiResponse<java.util.List<DeviationResponse>>> repeatCandidates(@PathVariable Long id) {
        return ApiResponse.ok(deviationService.repeatCandidates(id));
    }

    /**
     * Cross-module handoff: spawns a CAPA from this Deviation. Stamps the
     * new CAPA's record number on the Deviation's {@code linked_capa_number}.
     * Idempotent — returns null when already linked.
     */
    @PostMapping("/{id}/spawn-capa")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<com.qms.module.qms.capa.dto.response.CapaResponse>> spawnCapa(
            @PathVariable Long id,
            @RequestParam(required = false) String preliminaryInvestigation) {
        var capa = deviationService.spawnCapa(id, preliminaryInvestigation);
        return ApiResponse.ok(capa == null
                ? "Deviation already linked to a CAPA — no new record created"
                : "CAPA spawned from Deviation",
                capa);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('QMS_HARD_DELETE')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        deviationService.delete(id);
        return ApiResponse.noContent("Deviation deleted");
    }
}
