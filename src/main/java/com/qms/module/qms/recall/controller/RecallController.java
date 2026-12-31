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
    @PreAuthorize("@registers.sees()")
    public ResponseEntity<ApiResponse<List<Recall>>> list() { return ApiResponse.ok(service.list()); }

    @GetMapping("/{id}")
    @PreAuthorize("@registers.sees()")
    public ResponseEntity<ApiResponse<Recall>> get(@PathVariable Long id) { return ApiResponse.ok(service.get(id)); }

    @PostMapping
    @PreAuthorize("@registers.may('RECALL_MANAGE')")
    @Operation(summary = "Create DRAFT recall")
    public ResponseEntity<ApiResponse<Recall>> create(@RequestBody Recall req) {
        return ApiResponse.created("Recall created", service.create(req));
    }

    @PostMapping("/{id}/initiate")
    @PreAuthorize("@registers.may('RECALL_MANAGE')")
    public ResponseEntity<ApiResponse<Recall>> initiate(@PathVariable Long id) { return ApiResponse.ok(service.initiate(id)); }

    @PostMapping("/{id}/progress")
    @PreAuthorize("@registers.may('RECALL_MANAGE')")
    public ResponseEntity<ApiResponse<Recall>> progress(@PathVariable Long id) { return ApiResponse.ok(service.progress(id)); }

    @PostMapping("/{id}/complete")
    @PreAuthorize("@registers.may('RECALL_MANAGE')")
    public ResponseEntity<ApiResponse<Recall>> complete(@PathVariable Long id, @RequestBody(required = false) java.util.Map<String, String> body) { return ApiResponse.ok(service.complete(id, body == null ? null : body.get("note"))); }

    @PostMapping("/{id}/terminate")
    @PreAuthorize("@registers.may('RECALL_MANAGE')")
    public ResponseEntity<ApiResponse<Recall>> terminate(@PathVariable Long id, @RequestBody(required = false) java.util.Map<String, String> body) { return ApiResponse.ok(service.terminate(id, body == null ? null : body.get("note"))); }

    // Batches
    @GetMapping("/{id}/batches")
    @PreAuthorize("@registers.sees()")
    public ResponseEntity<ApiResponse<List<RecallBatch>>> batches(@PathVariable Long id) {
        return ApiResponse.ok(service.batches(id));
    }

    @PostMapping("/{id}/batches")
    @PreAuthorize("@registers.may('RECALL_MANAGE')")
    public ResponseEntity<ApiResponse<RecallBatch>> saveBatch(@PathVariable("id") Long recallId, @RequestBody RecallBatch req) {
        return ApiResponse.ok(service.saveBatch(recallId, req));
    }

    // Notices
    @GetMapping("/{id}/notices")
    @PreAuthorize("@registers.sees()")
    public ResponseEntity<ApiResponse<List<RecallNotice>>> notices(@PathVariable Long id) {
        return ApiResponse.ok(service.notices(id));
    }

    @PostMapping("/{id}/notices")
    @PreAuthorize("@registers.may('RECALL_MANAGE')")
    public ResponseEntity<ApiResponse<RecallNotice>> postNotice(@PathVariable("id") Long recallId, @RequestBody RecallNotice req) {
        return ApiResponse.ok(service.postNotice(recallId, req));
    }
}
