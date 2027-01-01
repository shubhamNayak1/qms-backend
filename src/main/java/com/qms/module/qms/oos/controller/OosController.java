package com.qms.module.qms.oos.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.oos.dto.OosPhaseAdvanceRequest;
import com.qms.module.qms.oos.dto.OosRequest;
import com.qms.module.qms.oos.dto.OosResponse;
import com.qms.module.qms.oos.service.OosService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Phase 3 Block #1 — OOS endpoints.
 *
 * Flow:
 *   POST   /qms/oos                       create DRAFT
 *   POST   /qms/oos/{id}/submit           DRAFT → PENDING_INVESTIGATION (phase IA)
 *   POST   /qms/oos/{id}/advance          stamp narrative; advance phase OR set outcome
 *   POST   /qms/oos/{id}/close            PENDING_HEAD_QA → CLOSED
 *   POST   /qms/oos/{id}/reject           PENDING_HEAD_QA → REJECTED
 */
@RestController
@RequestMapping("/api/v1/qms/oos")
@RequiredArgsConstructor
@Tag(name = "QMS · OOS (Out-of-Specification)")
@SecurityRequirement(name = "bearerAuth")
public class OosController {

    private final OosService service;

    @GetMapping
    @PreAuthorize("@registers.sees()")
    public ResponseEntity<ApiResponse<List<OosResponse>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("@registers.sees()")
    public ResponseEntity<ApiResponse<OosResponse>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("@registers.may('OOS_MANAGE')")
    @Operation(summary = "Create a new OOS (DRAFT)")
    public ResponseEntity<ApiResponse<OosResponse>> create(@RequestBody OosRequest req) {
        return ApiResponse.created("OOS created", service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@registers.may('OOS_MANAGE')")
    public ResponseEntity<ApiResponse<OosResponse>> update(@PathVariable Long id, @RequestBody OosRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("@registers.may('OOS_MANAGE')")
    @Operation(summary = "Submit DRAFT → PENDING_INVESTIGATION (starts Phase IA)")
    public ResponseEntity<ApiResponse<OosResponse>> submit(@PathVariable Long id) {
        return ApiResponse.ok(service.submit(id));
    }

    @PostMapping("/{id}/advance")
    @PreAuthorize("@registers.may('OOS_MANAGE')")
    @Operation(summary = "Record the current-phase narrative and advance (or terminate via outcome)")
    public ResponseEntity<ApiResponse<OosResponse>> advance(
            @PathVariable Long id, @RequestBody OosPhaseAdvanceRequest req) {
        return ApiResponse.ok(service.advancePhase(id, req));
    }

    @PostMapping("/{id}/raise-capa")
    @PreAuthorize("@registers.may('OOS_MANAGE') or @registers.may('OOS_DECIDE')")
    @Operation(summary = "Make a draft CAPA for this OOS and link it")
    public ResponseEntity<ApiResponse<OosResponse>> raiseCapa(
            @PathVariable Long id, @RequestBody(required = false) com.qms.module.qms.register.RegisterCapa.Wish body) {
        return ApiResponse.ok(service.raiseCapa(id, body));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("@registers.may('OOS_DECIDE')")
    @Operation(summary = "Head-QA closes an OOS at PENDING_HEAD_QA")
    public ResponseEntity<ApiResponse<OosResponse>> close(
            @PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        return ApiResponse.ok(service.close(id, body == null ? null : body.get("comment")));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@registers.may('OOS_DECIDE')")
    @Operation(summary = "Head-QA rejects an OOS at PENDING_HEAD_QA")
    public ResponseEntity<ApiResponse<OosResponse>> reject(
            @PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        return ApiResponse.ok(service.reject(id, body == null ? null : body.get("comment")));
    }
}
