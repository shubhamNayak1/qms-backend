package com.qms.module.dms.controller;

import com.qms.common.response.ApiResponse;
import com.qms.common.response.PageResponse;
import com.qms.module.dms.dto.request.*;
import com.qms.module.dms.dto.response.*;
import com.qms.module.dms.entity.DocumentReview;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.service.DocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.qms.common.exception.AppException;
import com.qms.module.dms.change.ChangeDtos;
import com.qms.module.dms.change.ChangeRequest;
import com.qms.module.dms.change.ChangeService;
import jakarta.validation.constraints.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * DMS REST API — Document lifecycle: upload → review → approve → publish → download.
 *
 * Upload pattern (multipart/form-data):
 *   Part "file"     — the binary file
 *   Part "metadata" — JSON-encoded UploadRequest with Content-Type: application/json
 *
 * Download pattern:
 *   Local storage  → file streamed through this endpoint (Content-Disposition: attachment)
 *   Cloud storage  → HTTP 200 + X-Download-URL header containing the pre-signed URL
 *                    The client should redirect to the signed URL for the actual download.
 */
@RestController
@RequestMapping("/api/v1/dms/documents")
@RequiredArgsConstructor
@Tag(name = "DMS — Documents",
     description = "Upload, version, approve, publish, and download controlled documents")
@SecurityRequirement(name = "bearerAuth")
public class DocumentController {

    private final com.qms.module.dms.text.DocumentTextService texts;
    private final com.qms.module.dms.retention.RetentionService retention;
    private final DocumentService documentService;
    private final ChangeService   changeService;

    // ═══════════════════════════════════════════════════════════
    // SEARCH & LIST
    // ═══════════════════════════════════════════════════════════

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Search documents",
               description = "All filters are optional and combinable. "
                           + "Only EFFECTIVE documents are visible to EMPLOYEE role. "
                           + "DOC_CONTROLLER and above see all statuses.")
    public ResponseEntity<ApiResponse<PageResponse<DocumentResponse>>> search(
            com.qms.module.dms.repository.DocumentFilter filter,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(documentService.search(filter, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get document metadata by database ID")
    public ResponseEntity<ApiResponse<DocumentResponse>> getById(@PathVariable Long id) {
        return ApiResponse.ok(documentService.getById(id));
    }

    @GetMapping("/number/{docNumber}/current")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get the current EFFECTIVE version of a document by doc number",
               description = "Returns 404 if no EFFECTIVE version exists.")
    public ResponseEntity<ApiResponse<DocumentResponse>> getCurrentVersion(
            @PathVariable String docNumber) {
        return ApiResponse.ok(documentService.getCurrentVersion(docNumber));
    }

    @GetMapping("/number/{docNumber}/versions")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Get the complete version history of a document")
    public ResponseEntity<ApiResponse<List<VersionSummaryResponse>>> getVersionHistory(
            @PathVariable String docNumber) {
        return ApiResponse.ok(documentService.getVersionHistory(docNumber));
    }

    @GetMapping("/{id}/approvals")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Get all approval records for a document")
    public ResponseEntity<ApiResponse<List<ApprovalResponse>>> getApprovals(
            @PathVariable Long id) {
        return ApiResponse.ok(documentService.getApprovals(id));
    }

    @GetMapping("/{id}/readers")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Who downloaded this version and who confirmed reading it")
    public ResponseEntity<ApiResponse<List<DocumentReaderResponse>>> getReaders(@PathVariable Long id) {
        return ApiResponse.ok(documentService.getReaders(id));
    }

    @GetMapping("/stats")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "DMS dashboard KPIs",
               description = "Returns document counts by status, expiring soon, and due for review.")
    public ResponseEntity<ApiResponse<DocumentStatsResponse>> getStats() {
        return ApiResponse.ok(documentService.getStats());
    }

    // ═══════════════════════════════════════════════════════════
    // UPLOAD — new document
    // ═══════════════════════════════════════════════════════════

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(
        summary = "Upload a new document",
        description = """
            **Multipart request:**
            - `file` — the binary file (PDF, Word, Excel, etc.)
            - `pdf` — optional: the PDF of a file that is none. Needed before the review.
            - `metadata` — JSON body with title, category, department, dates etc.

            **Example with curl:**
            ```bash
            curl -X POST /api/v1/dms/documents \\
              -H "Authorization: Bearer $TOKEN" \\
              -F "file=@/path/to/sop.pdf;type=application/pdf" \\
              -F 'metadata={"title":"Cleaning SOP","category":"SOP"};type=application/json'
            ```

            The returned document will be in **DRAFT** status.
            Submit it for review using `POST /{id}/submit`.
            """
    )
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201",
            description = "Document uploaded — status is DRAFT"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400",
            description = "Invalid file type, size exceeded, or validation error"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403",
            description = "Insufficient role")
    })
    public ResponseEntity<ApiResponse<DocumentResponse>> upload(
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestPart(value = "pdf", required = false) MultipartFile pdf,
            @RequestPart("metadata") @Valid UploadRequest metadata) {
        return ApiResponse.created("Document uploaded successfully",
                documentService.upload(file, pdf, metadata));
    }

    // ═══════════════════════════════════════════════════════════
    // UPLOAD — new version of existing document
    // ═══════════════════════════════════════════════════════════

    @PostMapping(value = "/{id}/new-version", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(
        summary = "Upload a new version of an existing document",
        description = """
            Creates a new DRAFT version linked to the parent document.

            Version numbering:
            - Normal update: 1.0 → 1.1 → 1.2 (minor bump)
            - After rejection: 1.0 → 2.0 (major bump — content change required)

            The current EFFECTIVE version stays live until this one becomes effective.
            Only one version can be in progress at a time.

            Provide a `changeSummary` in the metadata describing what changed.
            """
    )
    public ResponseEntity<ApiResponse<DocumentResponse>> uploadNewVersion(
            @PathVariable Long id,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestPart(value = "pdf", required = false) MultipartFile pdf,
            @RequestPart("metadata") @Valid UploadRequest metadata) {
        return ApiResponse.created("New version uploaded",
                documentService.uploadNewVersion(id, file, pdf, metadata));
    }

    @PostMapping(value = "/{id}/pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Add or replace the PDF of a draft that was uploaded as Word, Excel, PowerPoint or picture")
    public ResponseEntity<ApiResponse<DocumentResponse>> addPdf(@PathVariable Long id, @RequestPart("file") MultipartFile file) {
        return ApiResponse.ok("PDF added", documentService.addPdf(id, file));
    }

    // ═══════════════════════════════════════════════════════════
    // METADATA UPDATE
    // ═══════════════════════════════════════════════════════════

    @PutMapping("/{id}")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Update document metadata",
               description = "Only DRAFT documents can be updated. "
                           + "To change the file content, upload a new version.")
    public ResponseEntity<ApiResponse<DocumentResponse>> update(
            @PathVariable Long id,
            @Valid @RequestBody UpdateDocumentRequest request) {
        return ApiResponse.ok("Document updated", documentService.updateMetadata(id, request));
    }

    // ═══════════════════════════════════════════════════════════
    // WORKFLOW TRANSITIONS
    // ═══════════════════════════════════════════════════════════

    @PostMapping("/{id}/submit")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Submit a DRAFT document for approval review",
               description = "Transitions: DRAFT → UNDER_REVIEW")
    public ResponseEntity<ApiResponse<DocumentResponse>> submit(
            @PathVariable Long id,
            @RequestParam(required = false) String comments,
            @Valid @RequestBody(required = false) SubmitRequest request) {
        SubmitRequest req = request != null ? request : new SubmitRequest();
        if (req.getComments() == null) req.setComments(comments);
        return ApiResponse.ok("Document submitted for review", documentService.submit(id, req));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Approve a document under review",
               description = "Transitions: UNDER_REVIEW → APPROVED (when quorum is met). "
                           + "If multiple approvers are required, the document remains UNDER_REVIEW until quorum.")
    public ResponseEntity<ApiResponse<DocumentResponse>> approve(
            @PathVariable Long id,
            @Valid @RequestBody ApprovalRequest request) {
        return ApiResponse.ok("Document approved", documentService.approve(id, request));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Reject a document under review",
               description = "Transitions: UNDER_REVIEW → REJECTED. "
                           + "The author must upload a corrected new version.")
    public ResponseEntity<ApiResponse<DocumentResponse>> reject(
            @PathVariable Long id,
            @Valid @RequestBody ApprovalRequest request) {
        return ApiResponse.ok("Document rejected", documentService.reject(id, request));
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Publish an APPROVED document, making it EFFECTIVE",
               description = "Transitions: APPROVED → EFFECTIVE. With a future effective date the "
                           + "document stays APPROVED (scheduled) until that day. Any previous EFFECTIVE version is automatically SUPERSEDED.")
    public ResponseEntity<ApiResponse<DocumentResponse>> publish(
            @PathVariable Long id,
            @Valid @RequestBody PublishRequest request) {
        return ApiResponse.ok("Document is now effective", documentService.publish(id, request));
    }

    @PostMapping("/{id}/obsolete")
    @PreAuthorize("isAuthenticated()")   // ChangeService checks the DMS permission
    @Operation(summary = "Ask to retire an EFFECTIVE document",
               description = "Someone else with \"Mark Documents Obsolete\" decides the request; accepting it makes the document OBSOLETE.")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> obsolete(
            @PathVariable Long id,
            @Valid @RequestBody ObsoleteRequest request) {
        return ApiResponse.ok("Request to retire the document sent", changeService.raise(
                new ChangeDtos.Raise(ChangeRequest.Kind.RETIRE, id, null, request.getReason(), null, null, null), null));
    }

    @PostMapping("/{id}/emergency")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Emergency release: effective now, approved afterwards")
    public ResponseEntity<ApiResponse<DocumentResponse>> releaseInEmergency(@PathVariable Long id, @Valid @RequestBody EmergencyRequest request) {
        return ApiResponse.ok("Document is now effective", documentService.releaseInEmergency(id, request));
    }

    @PostMapping("/{id}/emergency/check")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Approve or refuse a document after its emergency release")
    public ResponseEntity<ApiResponse<DocumentResponse>> checkEmergency(@PathVariable Long id, @Valid @RequestBody EmergencyCheck request) {
        return ApiResponse.ok("Decision saved", documentService.checkEmergency(id, request));
    }

    @GetMapping("/without-owner")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Documents whose owner is not an active user")
    public ResponseEntity<ApiResponse<List<DocumentResponse>>> withoutOwner() { return ApiResponse.ok(documentService.withoutOwner()); }

    public record NewOwner(@NotEmpty(message = "Choose at least one document") @Size(max = 500) List<Long> ids, @NotNull(message = "Choose the new owner") Long ownerId,
                           @NotBlank(message = "Reason is required") @Size(max = 1000) String reason) {}

    @PutMapping("/owner")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Give several documents another owner", description = "Each document is changed and recorded by itself; the answer lists the ones that could not be changed.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> changeOwners(@Valid @RequestBody NewOwner request) {
        List<String> failed = new ArrayList<>();
        for (Long docId : new LinkedHashSet<>(request.ids())) {
            try { documentService.changeOwner(docId, request.ownerId(), request.reason()); }
            catch (AppException e) { failed.add(docId + ": " + e.getMessage()); }
        }
        return ApiResponse.ok(Map.of("changed", new LinkedHashSet<>(request.ids()).size() - failed.size(), "failed", failed));
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Withdraw a document before it becomes effective",
               description = "Transitions: DRAFT|UNDER_REVIEW|APPROVED → WITHDRAWN")
    public ResponseEntity<ApiResponse<DocumentResponse>> withdraw(
            @PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return ApiResponse.ok("Document withdrawn", documentService.withdraw(id, request.getReason()));
    }

    @PutMapping("/{id}/approvers")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Choose other approvers while a document is under review",
               description = "Replaces everyone who has not decided yet; at least one person.")
    public ResponseEntity<ApiResponse<DocumentResponse>> changeApprovers(
            @PathVariable Long id, @Valid @RequestBody SubmitRequest request) {
        return ApiResponse.ok("Approvers changed", documentService.changeApprovers(id, request));
    }

    @PutMapping("/{id}/owner")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Give a document another owner")
    public ResponseEntity<ApiResponse<DocumentResponse>> changeOwner(
            @PathVariable Long id, @Valid @RequestBody ChangeOwnerRequest request) {
        return ApiResponse.ok("Owner changed", documentService.changeOwner(id, request.getOwnerId(), request.getReason()));
    }

    // ═══════════════════════════════════════════════════════════
    // PERIODIC REVIEW
    // ═══════════════════════════════════════════════════════════

    @PostMapping("/{id}/reviews")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Record a periodic review",
               description = "outcome NO_CHANGE sets the next review date; CHANGE and RETIRE also raise a change request.")
    public ResponseEntity<ApiResponse<DocumentResponse>> review(
            @PathVariable Long id, @Valid @RequestBody ReviewRequest request) {
        return ApiResponse.ok("Review recorded", documentService.review(id, request));
    }

    @GetMapping("/{id}/reviews")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Periodic reviews of this version, newest first")
    public ResponseEntity<ApiResponse<List<DocumentReview>>> getReviews(@PathVariable Long id) {
        return ApiResponse.ok(documentService.getReviews(id));
    }

    // ═══════════════════════════════════════════════════════════
    // PEOPLE TO CHOOSE FROM
    // ═══════════════════════════════════════════════════════════

    @GetMapping("/{id}/compare")
    @PreAuthorize("isAuthenticated()")   // DocumentTextService checks the DMS permission
    @Operation(summary = "What changed between two versions")
    public ResponseEntity<ApiResponse<com.qms.module.dms.text.DocumentTextService.Comparison>> compare(@PathVariable Long id, @RequestParam("with") Long other) {
        return ApiResponse.ok(texts.compare(id, other));
    }

    @PostMapping("/{id}/keep/{what}")
    @PreAuthorize("isAuthenticated()")   // RetentionService checks the DMS permission
    @Operation(summary = "Archive and legal hold", description = "what: archive, restore, hold or lift")
    public ResponseEntity<ApiResponse<DocumentResponse>> keep(@PathVariable Long id, @PathVariable String what, @Valid @RequestBody ReasonRequest body) {
        switch (what) {
            case "archive" -> retention.archive(id, body.getReason());
            case "restore" -> retention.takeOut(id, body.getReason());
            case "hold"    -> retention.hold(id, body.getReason());
            case "lift"    -> retention.lift(id, body.getReason());
            default -> throw com.qms.common.exception.AppException.badRequest("Unknown action.");
        }
        return ApiResponse.ok(documentService.getById(id));
    }

    @GetMapping("/people")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Active people who can own a document")
    public ResponseEntity<ApiResponse<List<PersonResponse>>> getPeople() {
        return ApiResponse.ok(documentService.getPeople());
    }

    @GetMapping("/{id}/approver-candidates")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "People who may approve this version")
    public ResponseEntity<ApiResponse<List<PersonResponse>>> getApproverCandidates(
            @PathVariable Long id, @RequestParam(required = false) com.qms.module.dms.enums.ApprovalStep step) {
        return ApiResponse.ok(documentService.getApproverCandidates(id, step));
    }

    // ═══════════════════════════════════════════════════════════
    // DOWNLOAD
    // ═══════════════════════════════════════════════════════════

    @GetMapping("/{id}/download")
    @PreAuthorize("isAuthenticated()")
    @Operation(
        summary = "Download a document file",
        description = """
            `kind`: MARKED (default; an effective PDF says UNCONTROLLED COPY), ORIGINAL
            (needs its own permission), SOURCE (the file the PDF was made from) or VIEW (to read it on screen).

            Every download is logged. When the header X-Download-Log-Id is set, the reader
            still has to confirm reading with `POST /downloads/{downloadLogId}/acknowledge`.
            """
    )
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
        content = @Content(mediaType = "application/octet-stream",
        schema = @Schema(type = "string", format = "binary")))
    public ResponseEntity<byte[]> download(
            @PathVariable Long id,
            @RequestParam(defaultValue = "MARKED") com.qms.module.dms.entity.DocumentDownloadLog.Kind kind,
            HttpServletRequest request) {
        return documentService.download(id, kind, request);
    }

    @PostMapping("/{id}/archived")
    @PreAuthorize("isAuthenticated()")   // DocumentService checks the DMS permission
    @Operation(summary = "Download a SUPERSEDED / OBSOLETE / WITHDRAWN version (UR-08)",
               description = "Needs a written reason. Signed and logged in qms_dms_archived_download_log.")
    public ResponseEntity<byte[]> downloadArchived(
            @PathVariable Long id, @Valid @RequestBody ReasonRequest body, HttpServletRequest request) {
        return documentService.downloadArchived(id, body.getReason(), request);
    }

    @PostMapping("/downloads/{downloadLogId}/acknowledge")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Acknowledge reading a controlled document",
               description = "Required for controlled documents. "
                           + "The downloadLogId is returned in the download log.")
    public ResponseEntity<ApiResponse<Void>> acknowledge(
            @PathVariable Long downloadLogId) {
        documentService.acknowledge(downloadLogId);
        return ApiResponse.noContent("Document acknowledged");
    }
}
