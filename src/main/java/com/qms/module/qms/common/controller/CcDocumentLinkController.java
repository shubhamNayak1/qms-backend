package com.qms.module.qms.common.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import com.qms.module.qms.common.dto.response.CcDocumentLinkResponse;
import com.qms.module.qms.common.service.CcDocumentLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Block #16 — endpoints for the CC ⇄ Document link table.
 *
 * Reads are open to anyone authenticated (useful for the doc-detail page
 * showing "changed by CC-2026-…"). Mutations require the CC MANAGE perm,
 * which the existing @PreAuthorize on the CC module already uses.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Change Control Document Links")
@SecurityRequirement(name = "bearerAuth")
@PartOf({Product.QMS, Product.DMS})
public class CcDocumentLinkController {

    private final CcDocumentLinkService linkService;
    private final com.qms.module.qms.common.access.QmsAccess access;

    @GetMapping("/api/v1/qms/change-controls/{ccId}/documents")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List documents linked to a change control (newest first)")
    public ResponseEntity<ApiResponse<List<CcDocumentLinkResponse>>>
            listForCc(@PathVariable Long ccId) {
        return ApiResponse.ok(linkService.linksForCc(ccId).stream()
                .map(linkService::visible).toList());
    }

    @GetMapping("/api/v1/dms/documents/{docId}/change-controls")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List change controls that updated a given document")
    public ResponseEntity<ApiResponse<List<CcDocumentLinkResponse>>>
            listForDoc(@PathVariable Long docId) {
        return ApiResponse.ok(linkService.linksForDoc(docId).stream()
                .map(linkService::visible).toList());
    }

    @PostMapping("/api/v1/qms/change-controls/{ccId}/documents/{docId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Link a document to a change control")
    public ResponseEntity<ApiResponse<CcDocumentLinkResponse>>
            link(@PathVariable Long ccId, @PathVariable Long docId) {
        access.require(com.qms.common.enums.QmsRecordType.CHANGE_CONTROL, com.qms.module.qms.common.access.QmsAction.LINK_DOCUMENTS);
        return ApiResponse.created("Document linked",
                CcDocumentLinkResponse.from(linkService.link(ccId, docId)));
    }

}
