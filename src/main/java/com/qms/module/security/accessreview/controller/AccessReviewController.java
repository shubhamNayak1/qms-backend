package com.qms.module.security.accessreview.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.accessreview.entity.AccessReviewCycle;
import com.qms.module.security.accessreview.entity.AccessReviewLine;
import com.qms.module.security.accessreview.entity.AccessReviewLine.Verdict;
import com.qms.module.security.accessreview.service.AccessReviewService;
import com.qms.module.security.accessreview.service.EffectivePermissionsService;
import com.qms.module.user.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/access-review")
@RequiredArgsConstructor
@Tag(name = "Admin · Access Review")
@SecurityRequirement(name = "bearerAuth")
public class AccessReviewController {

    private final AccessReviewService          service;
    private final EffectivePermissionsService  effPerms;
    private final OrgSecurityService           orgSecurity;

    // Cycles ────────────────────────────────────────────────

    @GetMapping("/cycles")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<AccessReviewCycle>>> listCycles() {
        return ApiResponse.ok(service.listCycles());
    }

    @GetMapping("/cycles/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<AccessReviewCycle>> getCycle(@PathVariable Long id) {
        return ApiResponse.ok(service.getCycle(id));
    }

    @PostMapping("/cycles")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<AccessReviewCycle>> createCycle(@RequestBody AccessReviewCycle req) {
        return ApiResponse.created("Cycle created", service.createCycle(req));
    }

    @PostMapping("/cycles/{id}/open")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Operation(summary = "Generate lines and set cycle to OPEN")
    public ResponseEntity<ApiResponse<AccessReviewCycle>> open(@PathVariable Long id) {
        return ApiResponse.ok("Cycle opened", service.openCycle(id));
    }

    @PostMapping("/cycles/{id}/close")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<AccessReviewCycle>> close(@PathVariable Long id) {
        return ApiResponse.ok("Cycle closed", service.closeCycle(id));
    }

    @GetMapping("/cycles/{id}/summary")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Map<String, Long>>> summary(@PathVariable Long id) {
        return ApiResponse.ok(service.summary(id));
    }

    // Lines ─────────────────────────────────────────────────

    @GetMapping("/cycles/{id}/lines")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<AccessReviewLine>>> lines(@PathVariable Long id) {
        return ApiResponse.ok(service.linesFor(id));
    }

    @GetMapping("/lines/mine")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<AccessReviewLine>>> mine() {
        Long me = orgSecurity.currentUser().map(User::getId)
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        return ApiResponse.ok(service.pendingForReviewer(me));
    }

    @PostMapping("/lines/{lineId}/attest")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER') or @accessReviewService.isReviewerOf(#lineId)")
    public ResponseEntity<ApiResponse<AccessReviewLine>> attest(
            @PathVariable Long lineId,
            @RequestBody Map<String, String> body) {
        Verdict v;
        try {
            v = Verdict.valueOf(body.getOrDefault("verdict", "").toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw AppException.badRequest("Invalid verdict.");
        }
        return ApiResponse.ok("Attested", service.attest(lineId, v, body.get("comment")));
    }

    // Effective permissions viewer (block #6) ────────────────

    @GetMapping("/effective-permissions/{userId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "Resolve union + per-role breakdown of permissions for a user")
    public ResponseEntity<ApiResponse<EffectivePermissionsService.EffectivePermissionsDto>> eff(
            @PathVariable Long userId) {
        return ApiResponse.ok(effPerms.resolve(userId));
    }
}
