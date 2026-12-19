package com.qms.module.qms.savedview.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.savedview.dto.QmsSavedViewRequest;
import com.qms.module.qms.savedview.dto.QmsSavedViewResponse;
import com.qms.module.qms.savedview.service.QmsSavedViewService;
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
@RequestMapping("/api/v1/qms/saved-views")
@RequiredArgsConstructor
@Tag(name = "QMS Saved Views", description = "Named filter bundles for QMS list pages")
@SecurityRequirement(name = "bearerAuth")
public class QmsSavedViewController {

    private final QmsSavedViewService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List views visible to the caller for one module")
    public ResponseEntity<ApiResponse<List<QmsSavedViewResponse>>> list(
            @RequestParam("module") String moduleKey) {
        return ApiResponse.ok(service.list(moduleKey));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Create a saved view (owner = caller)")
    public ResponseEntity<ApiResponse<QmsSavedViewResponse>> create(
            @Valid @RequestBody QmsSavedViewRequest req) {
        return ApiResponse.created("Saved view created", service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Rename or re-save filters on an owned view")
    public ResponseEntity<ApiResponse<QmsSavedViewResponse>> update(
            @PathVariable Long id,
            @Valid @RequestBody QmsSavedViewRequest req) {
        return ApiResponse.ok("Updated", service.update(id, req));
    }

    @PatchMapping("/{id}/default")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Pin this view as the caller's default for its module")
    public ResponseEntity<ApiResponse<QmsSavedViewResponse>> setDefault(@PathVariable Long id) {
        return ApiResponse.ok("Default set", service.setDefault(id));
    }

    /** Saved views are never deleted. */
    @PatchMapping("/{id}/disable")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Disable an owned saved view")
    public ResponseEntity<ApiResponse<Void>> disable(@PathVariable Long id) {
        service.setDisabled(id, true);
        return ApiResponse.ok("Saved view disabled", null);
    }

    @PatchMapping("/{id}/enable")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Enable an owned saved view")
    public ResponseEntity<ApiResponse<Void>> enable(@PathVariable Long id) {
        service.setDisabled(id, false);
        return ApiResponse.ok("Saved view enabled", null);
    }
}
