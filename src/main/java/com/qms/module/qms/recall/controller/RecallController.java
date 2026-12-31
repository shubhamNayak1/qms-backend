package com.qms.module.qms.recall.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.recall.entity.Recall;
import com.qms.module.qms.recall.entity.RecallBatch;
import com.qms.module.qms.recall.entity.RecallNotice;
import com.qms.module.qms.recall.service.RecallService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/qms/recall")
@RequiredArgsConstructor
@Tag(name = "QMS · Recall")
@SecurityRequirement(name = "bearerAuth")
public class RecallController {

    private final RecallService service;

    // Header
    @GetMapping
    @PreAuthorize("@qmsAccess.seesAny()")
    public ResponseEntity<ApiResponse<List<Recall>>> list() { return ApiResponse.ok(service.list()); }

    @GetMapping("/{id}")
    @PreAuthorize("@qmsAccess.seesAny()")
    public ResponseEntity<ApiResponse<Recall>> get(@PathVariable Long id) { return ApiResponse.ok(service.get(id)); }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Create DRAFT recall")
    public ResponseEntity<ApiResponse<Recall>> create(@RequestBody Recall req) {
        return ApiResponse.created("Recall created", service.create(req));
    }

    @PostMapping("/{id}/initiate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Recall>> initiate(@PathVariable Long id) { return ApiResponse.ok(service.initiate(id)); }

    @PostMapping("/{id}/progress")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Recall>> progress(@PathVariable Long id) { return ApiResponse.ok(service.progress(id)); }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Recall>> complete(@PathVariable Long id) { return ApiResponse.ok(service.complete(id)); }

    @PostMapping("/{id}/terminate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Recall>> terminate(@PathVariable Long id) { return ApiResponse.ok(service.terminate(id)); }

    // Batches
    @GetMapping("/{id}/batches")
    @PreAuthorize("@qmsAccess.seesAny()")
    public ResponseEntity<ApiResponse<List<RecallBatch>>> batches(@PathVariable Long id) {
        return ApiResponse.ok(service.batches(id));
    }

    @PostMapping("/{id}/batches")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<RecallBatch>> saveBatch(@PathVariable("id") Long recallId, @RequestBody RecallBatch req) {
        return ApiResponse.ok(service.saveBatch(recallId, req));
    }

    // Notices
    @GetMapping("/{id}/notices")
    @PreAuthorize("@qmsAccess.seesAny()")
    public ResponseEntity<ApiResponse<List<RecallNotice>>> notices(@PathVariable Long id) {
        return ApiResponse.ok(service.notices(id));
    }

    @PostMapping("/{id}/notices")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<RecallNotice>> postNotice(@PathVariable("id") Long recallId, @RequestBody RecallNotice req) {
        return ApiResponse.ok(service.postNotice(recallId, req));
    }
}
