package com.qms.module.qms.common.controller;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.response.ApiResponse;
import com.qms.module.qms.common.dto.request.QmsDepartmentActionItemRequest;
import com.qms.module.qms.common.dto.request.QmsDepartmentAttachmentDecision;
import com.qms.module.qms.common.dto.request.QmsDepartmentAttachmentRequest;
import com.qms.module.qms.common.dto.request.QmsDepartmentCommentRequest;
import com.qms.module.qms.common.dto.request.QmsLineItemRequest;
import com.qms.module.qms.common.dto.request.TargetDateExtensionDecision;
import com.qms.module.qms.common.dto.request.TargetDateExtensionRequest;
import com.qms.module.qms.common.dto.response.QmsDepartmentActionItemResponse;
import com.qms.module.qms.common.dto.response.QmsDepartmentAttachmentResponse;
import com.qms.module.qms.common.dto.response.QmsDepartmentCommentResponse;
import com.qms.module.qms.common.dto.response.QmsLineItemResponse;
import com.qms.module.qms.common.dto.response.TargetDateExtensionResponse;
import com.qms.module.qms.common.service.QmsDepartmentActionItemService;
import com.qms.module.qms.common.service.QmsDepartmentAttachmentService;
import com.qms.module.qms.common.service.QmsDepartmentCommentService;
import com.qms.module.qms.common.service.EsignatureService;
import com.qms.module.qms.common.service.QmsLineItemService;
import com.qms.module.qms.common.service.TargetDateExtensionService;
import com.qms.module.qms.common.dto.response.QmsEsignatureResponse;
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
 * Common QMS endpoints shared by every sub-module (CAPA, Deviation,
 * Incident, Change Control, Market Complaint).
 *
 * Routes are scoped by record type so the same UI components and APIs
 * work uniformly across the whole module:
 *
 *   /api/v1/qms/{recordType}/{recordId}/line-items
 *   /api/v1/qms/{recordType}/{recordId}/department-comments
 *   /api/v1/qms/{recordType}/{recordId}/target-date-extension
 *
 * recordType is the lower-case enum name: capa | deviation | incident |
 * change-control | market-complaint.
 */
@RestController
@RequestMapping("/api/v1/qms/{recordType}/{recordId}")
@RequiredArgsConstructor
@Tag(name = "QMS Common", description = "Cross-module QMS endpoints (line items, dept comments, target-date extension)")
@SecurityRequirement(name = "bearerAuth")
public class QmsCommonController {

    private final QmsLineItemService             lineItemService;
    private final QmsDepartmentCommentService    deptCommentService;
    private final QmsDepartmentAttachmentService deptAttachmentService;
    private final QmsDepartmentActionItemService deptActionItemService;
    private final TargetDateExtensionService     extensionService;
    private final EsignatureService              esignatureService;
    private final com.qms.module.qms.common.service.QmsRecordLookupService              recordLookup;
    private final com.qms.module.admin.workflow.service.CurrentWorkflowService          currentWorkflow;

    @GetMapping("/workflow")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Live workflow for this record: route, next moves, and what the caller may do")
    public ResponseEntity<ApiResponse<com.qms.module.admin.workflow.service.CurrentWorkflowService.RecordWorkflow>> workflow(
            @PathVariable String recordType,
            @PathVariable Long   recordId) {
        return ApiResponse.ok(currentWorkflow.forRecord(
                recordLookup.findByTypeAndId(parseType(recordType), recordId)));
    }

    // ─────────────────────────────────────────────────────────
    //  Line items — repeating "existing/proposed/justification" rows
    // ─────────────────────────────────────────────────────────

    @GetMapping("/line-items")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List line items on a QMS record")
    public ResponseEntity<ApiResponse<List<QmsLineItemResponse>>> listLineItems(
            @PathVariable String recordType,
            @PathVariable Long   recordId) {
        return ApiResponse.ok(lineItemService.listForScreen(parseType(recordType), recordId));
    }

    @PostMapping("/line-items")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Add a line item")
    public ResponseEntity<ApiResponse<QmsLineItemResponse>> createLineItem(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @Valid @RequestBody  QmsLineItemRequest request) {
        return ApiResponse.created("Line item added",
                lineItemService.create(parseType(recordType), recordId, request));
    }

    @PutMapping("/line-items/{lineItemId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Update a line item (used by Initiator and during verification)")
    public ResponseEntity<ApiResponse<QmsLineItemResponse>> updateLineItem(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   lineItemId,
            @Valid @RequestBody  QmsLineItemRequest request) {
        return ApiResponse.ok("Line item updated",
                lineItemService.update(lineItemId, request));
    }

    // Rows inside a record are never deleted: they are voided with a reason and stay on the record.
    public record VoidRequest(String reason) {}

    @PostMapping("/line-items/{lineItemId}/void")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Void a line item (reason required; the row stays on the record)")
    public ResponseEntity<ApiResponse<Void>> voidLineItem(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   lineItemId,
            @RequestBody  VoidRequest body) {
        lineItemService.voidRow(lineItemId, body == null ? null : body.reason());
        return ApiResponse.ok("Line item voided", null);
    }

    // ─────────────────────────────────────────────────────────
    //  Department comments — fan-out comment requests
    // ─────────────────────────────────────────────────────────

    @GetMapping("/department-comments")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List department-comment rows on a QMS record")
    public ResponseEntity<ApiResponse<List<QmsDepartmentCommentResponse>>> listDeptComments(
            @PathVariable String recordType,
            @PathVariable Long   recordId) {
        return ApiResponse.ok(deptCommentService.listForScreen(parseType(recordType), recordId));
    }

    @PostMapping("/department-comments")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Request a comment from a specific department",
               description = "QA Reviewer / QA Head only. The dept's HOD will fill it in via PUT /department-comments/{id}.")
    public ResponseEntity<ApiResponse<QmsDepartmentCommentResponse>> requestDeptComment(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @Valid @RequestBody  QmsDepartmentCommentRequest request) {
        return ApiResponse.created("Comment requested",
                deptCommentService.request(parseType(recordType), recordId, request));
    }

    @PutMapping("/department-comments/{commentRowId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Fill in a department comment (HOD of the targeted department only)")
    public ResponseEntity<ApiResponse<QmsDepartmentCommentResponse>> fillDeptComment(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   commentRowId,
            @Valid @RequestBody  QmsDepartmentCommentRequest request) {
        return ApiResponse.ok("Comment recorded",
                deptCommentService.fill(commentRowId, request));
    }

    // Void a PENDING comment request so QA can fix an accidental invite.
    // COMPLETED rows are protected by the service layer. The voided row no
    // longer blocks the record's department-comment gate.
    @PostMapping("/department-comments/{commentRowId}/void")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Void a PENDING department comment request (QA Reviewer / QA Head; reason required)")
    public ResponseEntity<ApiResponse<Void>> voidDeptComment(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   commentRowId,
            @RequestBody  VoidRequest body) {
        deptCommentService.voidRow(commentRowId, body == null ? null : body.reason());
        return ApiResponse.ok("Department comment request voided", null);
    }

    // ─────────────────────────────────────────────────────────
    //  Department action items — Round-N (2026-07-04) tester CC-Point-2
    //  · Issue 6. Each dept-comment row can now carry many action items,
    //  each with its own target date and status. Path is nested under
    //  the parent comment row so authorisation flows through the
    //  parent's dept.
    // ─────────────────────────────────────────────────────────

    @GetMapping("/department-comments/{commentRowId}/action-items")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List action items attached to a dept-comment row")
    public ResponseEntity<ApiResponse<List<QmsDepartmentActionItemResponse>>> listActionItems(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   commentRowId) {
        return ApiResponse.ok(deptActionItemService.listForScreen(commentRowId));
    }

    @PostMapping("/department-comments/{commentRowId}/action-items")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Add an action item to a dept-comment row (dept HOD only)")
    public ResponseEntity<ApiResponse<QmsDepartmentActionItemResponse>> createActionItem(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   commentRowId,
            @Valid @RequestBody  QmsDepartmentActionItemRequest request) {
        return ApiResponse.created("Action item added",
                deptActionItemService.create(commentRowId, request));
    }

    @PutMapping("/department-comments/{commentRowId}/action-items/{itemId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Edit an action item (dept HOD only) — description / target date / status")
    public ResponseEntity<ApiResponse<QmsDepartmentActionItemResponse>> updateActionItem(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   commentRowId,
            @PathVariable Long   itemId,
            @Valid @RequestBody  QmsDepartmentActionItemRequest request) {
        return ApiResponse.ok("Action item updated",
                deptActionItemService.update(itemId, request));
    }

    @PostMapping("/department-comments/{commentRowId}/action-items/{itemId}/void")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Void an action item (dept HOD only; reason required)")
    public ResponseEntity<ApiResponse<Void>> voidActionItem(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   commentRowId,
            @PathVariable Long   itemId,
            @RequestBody  VoidRequest body) {
        deptActionItemService.voidRow(itemId, body == null ? null : body.reason());
        return ApiResponse.ok("Action item voided", null);
    }

    // ─────────────────────────────────────────────────────────
    //  Department attachments — per-dept upload + Head QA approval rows
    //  backing the PENDING_ATTACHMENTS gate (Deviation / Incident / CAPA /
    //  Change Control). Mirrors the dept-comments pattern but for files.
    // ─────────────────────────────────────────────────────────

    @GetMapping("/department-attachments")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List department attachment rows on a QMS record")
    public ResponseEntity<ApiResponse<List<QmsDepartmentAttachmentResponse>>> listDeptAttachments(
            @PathVariable String recordType,
            @PathVariable Long   recordId) {
        return ApiResponse.ok(deptAttachmentService.listForScreen(parseType(recordType), recordId));
    }

    @PostMapping("/department-attachments")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "QA Reviewer / Head QA invites a department to upload its attachment")
    public ResponseEntity<ApiResponse<QmsDepartmentAttachmentResponse>> requestDeptAttachment(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @Valid @RequestBody  QmsDepartmentAttachmentRequest request) {
        return ApiResponse.created("Department invited to upload",
                deptAttachmentService.request(parseType(recordType), recordId, request));
    }

    @PutMapping("/department-attachments/{rowId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Department uploads / updates its attachment row")
    public ResponseEntity<ApiResponse<QmsDepartmentAttachmentResponse>> uploadDeptAttachment(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   rowId,
            @Valid @RequestBody  QmsDepartmentAttachmentRequest request) {
        return ApiResponse.ok("Attachment uploaded",
                deptAttachmentService.upload(rowId, request));
    }

    @PostMapping("/department-attachments/{rowId}/decide")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Head QA approves or rejects a department attachment row")
    public ResponseEntity<ApiResponse<QmsDepartmentAttachmentResponse>> decideDeptAttachment(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   rowId,
            @Valid @RequestBody  QmsDepartmentAttachmentDecision decision) {
        return ApiResponse.ok("Attachment decision recorded",
                deptAttachmentService.decide(rowId, decision));
    }

    @PostMapping("/department-attachments/{rowId}/void")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Void a non-APPROVED attachment row (e.g. invited the wrong dept; reason required)")
    public ResponseEntity<ApiResponse<Void>> voidDeptAttachment(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   rowId,
            @RequestBody  VoidRequest body) {
        deptAttachmentService.voidRow(rowId, body == null ? null : body.reason());
        return ApiResponse.ok("Attachment row voided", null);
    }

    @GetMapping("/department-attachments/{rowId}/versions")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Upload history for a dept-attachment row — newest first")
    public ResponseEntity<ApiResponse<java.util.List<com.qms.module.qms.common.dto.response.QmsAttachmentVersionResponse>>>
            deptAttachmentVersions(@PathVariable String recordType,
                                    @PathVariable Long   recordId,
                                    @PathVariable Long   rowId) {
        return ApiResponse.ok(deptAttachmentService.versions(rowId));
    }

    // ── Batch C RED-5 (2026-07-19) ──────────────────────────

    @GetMapping("/department-attachments/action-items")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List action items belonging to a specific department for the attachment upload picker")
    public ResponseEntity<ApiResponse<List<com.qms.module.qms.common.dto.response.QmsDepartmentActionItemResponse>>>
    listActionItemsForDept(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @org.springframework.web.bind.annotation.RequestParam Long departmentId) {
        return ApiResponse.ok(deptAttachmentService
                .listActionItemsForDept(parseType(recordType), recordId, departmentId));
    }

    @PostMapping("/department-action-items/{itemId}/extension")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Dept HOD records / overwrites the extension date on an overdue action item")
    public ResponseEntity<ApiResponse<com.qms.module.qms.common.dto.response.QmsDepartmentActionItemResponse>>
    recordActionItemExtension(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @PathVariable Long   itemId,
            @Valid @RequestBody  com.qms.module.qms.common.dto.request.QmsActionItemExtensionRequest req) {
        return ApiResponse.ok("Extension recorded",
                deptActionItemService.recordExtension(itemId, req.getExtensionDate(), req.getExtensionReason()));
    }

    // ─────────────────────────────────────────────────────────
    //  Target-date extension — inline approval workflow
    // ─────────────────────────────────────────────────────────

    @GetMapping("/target-date-extension")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Read the current target-date extension state")
    public ResponseEntity<ApiResponse<TargetDateExtensionResponse>> getExtension(
            @PathVariable String recordType,
            @PathVariable Long   recordId) {
        return ApiResponse.ok(extensionService.get(parseType(recordType), recordId));
    }

    @PostMapping("/target-date-extension")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Initiator requests an extension of the target completion date")
    public ResponseEntity<ApiResponse<TargetDateExtensionResponse>> requestExtension(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @Valid @RequestBody  TargetDateExtensionRequest request) {
        return ApiResponse.created("Extension requested",
                extensionService.request(parseType(recordType), recordId, request));
    }

    @PostMapping("/target-date-extension/decide")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "HOD / QA Reviewer approves or rejects an extension request")
    public ResponseEntity<ApiResponse<TargetDateExtensionResponse>> decideExtension(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @Valid @RequestBody  TargetDateExtensionDecision decision) {
        return ApiResponse.ok("Extension decision recorded",
                extensionService.decide(parseType(recordType), recordId, decision));
    }

    @GetMapping("/esignatures")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "All e-signatures recorded for a record (newest first)")
    public ResponseEntity<ApiResponse<List<QmsEsignatureResponse>>>
            esignatures(@PathVariable String recordType,
                         @PathVariable Long   recordId) {
        var rows = esignatureService.history(parseType(recordType).name(), recordId)
                .stream().map(QmsEsignatureResponse::from).toList();
        return ApiResponse.ok(rows);
    }

    @GetMapping("/target-date-extension/history")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Full extension-request history for a record")
    public ResponseEntity<ApiResponse<java.util.List<com.qms.module.qms.common.dto.response.TcdExtensionHistoryResponse>>>
            extensionHistory(@PathVariable String recordType,
                              @PathVariable Long   recordId) {
        return ApiResponse.ok(extensionService.history(parseType(recordType), recordId));
    }

    // ─────────────────────────────────────────────────────────
    //  Helpers
    // ─────────────────────────────────────────────────────────

    /**
     * Maps a URL slug to the QmsRecordType enum.
     * Accepts both kebab-case ("change-control") and underscore form
     * ("CHANGE_CONTROL") for caller flexibility.
     */
    private QmsRecordType parseType(String slug) {
        if (slug == null) {
            throw new IllegalArgumentException("recordType is required");
        }
        return QmsRecordType.valueOf(slug.toUpperCase().replace('-', '_'));
    }
}
