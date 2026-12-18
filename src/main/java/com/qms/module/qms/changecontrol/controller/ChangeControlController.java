package com.qms.module.qms.changecontrol.controller;

import com.qms.module.qms.common.dto.request.WorkflowActionRequest;
import com.qms.module.qms.common.workflow.QmsSignatureContext;
import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.common.response.ApiResponse;
import com.qms.common.response.PageResponse;
import com.qms.module.qms.changecontrol.dto.request.ChangeControlRequest;
import com.qms.module.qms.changecontrol.dto.response.ChangeControlResponse;
import com.qms.module.qms.changecontrol.service.ChangeControlService;
import com.qms.module.qms.common.dto.request.WorkflowRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/qms/change-controls")
@RequiredArgsConstructor
@Tag(name = "Change Control", description = "Change control management — process, equipment, document changes")
@SecurityRequirement(name = "bearerAuth")
public class ChangeControlController {

    private final ChangeControlService changeControlService;
    // Round-N (2026-07-04) tester CC-Point-2 · new "Report" ask.
    private final com.qms.module.qms.changecontrol.export.ChangeControlPdfReportService pdfReportService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<PageResponse<ChangeControlResponse>>> search(
            @RequestParam(required = false) QmsStatus status,
            @RequestParam(required = false) Priority  priority,
            @RequestParam(required = false) String    changeType,
            @RequestParam(required = false) String    riskLevel,
            @RequestParam(required = false) Long      assignedTo,
            @RequestParam(required = false) String    department,
            @RequestParam(required = false) String    search,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(changeControlService.search(status, priority, changeType,
                riskLevel, assignedTo, department, search, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> getById(@PathVariable Long id) {
        return ApiResponse.ok(changeControlService.getById(id));
    }

    /**
     * Round-N (2026-07-04) tester CC-Point-2 · new "Report" ask.
     * Streams a printable PDF snapshot of the Change Control record in the
     * layout supplied by the tester (Vinfro CC form).
     */
    @GetMapping(value = "/{id}/report.pdf", produces = "application/pdf")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Download the Change Control form as PDF")
    public ResponseEntity<byte[]> reportPdf(@PathVariable Long id) {
        ChangeControlResponse cc = changeControlService.getById(id);
        byte[] pdf = pdfReportService.render(cc);
        String filename = "CC-Report-" + (cc.getRecordNumber() != null
                ? cc.getRecordNumber().replaceAll("[^A-Za-z0-9_-]", "_")
                : String.valueOf(id)) + ".pdf";
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .header("Content-Type", "application/pdf")
                .body(pdf);
    }

        @PostMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Raise a new Change Control request")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> create(@Valid @RequestBody ChangeControlRequest req) {
        return ApiResponse.created("Change Control created", changeControlService.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> update(@PathVariable Long id, @Valid @RequestBody ChangeControlRequest req) {
        return ApiResponse.ok("Change Control updated", changeControlService.update(id, req));
    }

    @PostMapping("/{id}/transition")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> transition(@PathVariable Long id, @Valid @RequestBody WorkflowRequest req) {
        return ApiResponse.ok("Status updated", changeControlService.transition(id, req));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> submit(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "SUBMIT", () -> ApiResponse.ok("Submitted for approval", changeControlService.submit(id, remark)));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> approve(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "APPROVE", () -> ApiResponse.ok("Change Control approved", changeControlService.approve(id, remark)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> reject(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "REJECT", () -> ApiResponse.ok("Change Control rejected", changeControlService.reject(id, remark)));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> close(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "CLOSE", () -> ApiResponse.ok("Change Control closed", changeControlService.close(id, remark)));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> cancel(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestBody(required = false) WorkflowActionRequest body) {
        String remark = WorkflowActionRequest.commentOf(body, comment);
        return QmsSignatureContext.signed(body, "CANCEL", () -> ApiResponse.ok("Change Control cancelled", changeControlService.cancel(id, remark)));
    }

    @PostMapping("/{id}/reopen")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> reopen(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestParam(required = false, name = "signaturePassword") String signaturePassword,
            @RequestBody(required = false) WorkflowActionRequest body) {
        return ApiResponse.ok("Change Control reopened",
                changeControlService.reopen(id, WorkflowActionRequest.commentOf(body, comment), WorkflowActionRequest.passwordOf(body, signaturePassword)));
    }

    /**
     * Cross-module handoff: spawns a CAPA from this Change Control. Stamps
     * the new CAPA's record number on the CC's {@code linked_capa_number}.
     */
    @PostMapping("/{id}/spawn-capa")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> spawnCapa(
            @PathVariable Long id,
            @RequestParam(required = false) String preliminaryInvestigation) {
        return ApiResponse.ok("CAPA spawned from Change Control",
                changeControlService.spawnCapa(id, preliminaryInvestigation));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('QMS_HARD_DELETE')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        changeControlService.delete(id);
        return ApiResponse.noContent("Change Control deleted");
    }

    /**
     * Phase 4 Stage 7E — mark customer / regulatory notification sent.
     *
     * {@code which} is CUSTOMER or REGULATORY. Flips required+sent=true
     * and stamps sent-at = now. Idempotent — safe to re-call.
     */
    @PostMapping("/{id}/notifications/mark-sent")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark a CUSTOMER or REGULATORY notification as sent (stamps sent_at = now)")
    public ResponseEntity<ApiResponse<ChangeControlResponse>> markNotificationSent(
            @PathVariable Long id,
            @RequestParam String which) {
        return ApiResponse.ok("Notification marked sent",
                changeControlService.markNotificationSent(id, which));
    }
}
