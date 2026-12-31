package com.qms.module.lms.controller;

import com.qms.common.product.ClientStaffOnly;
import com.qms.common.response.ApiResponse;
import com.qms.common.response.PageResponse;
import com.qms.module.lms.dto.request.BulkEnrollmentRequest;
import com.qms.module.lms.dto.request.ContentProgressRequest;
import com.qms.module.lms.dto.request.EnrollmentRequest;
import com.qms.module.lms.dto.request.WaiverRequest;
import com.qms.module.lms.dto.response.EnrollmentResponse;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.service.EnrollmentService;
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
@RequestMapping("/api/v1/lms/enrollments")
@RequiredArgsConstructor
@Tag(name = "LMS — Enrollments", description = "Assign training programs to users and track completion")
@SecurityRequirement(name = "bearerAuth")
public class EnrollmentController {

    private final EnrollmentService enrollmentService;

    // ── Search & Read ────────────────────────────────────────

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER','MANAGER','AUDITOR') or @orgSecurity.isCurrentUserQaHead()")
    @Operation(summary = "Search enrollments with optional filters",
               description = "Pass overdue=true to list only overdue assignments.")
    public ResponseEntity<ApiResponse<PageResponse<EnrollmentResponse>>> search(
            @RequestParam(required = false) Long             userId,
            @RequestParam(required = false) Long             programId,
            @RequestParam(required = false) EnrollmentStatus status,
            @RequestParam(required = false) String           department,
            @RequestParam(required = false) Boolean          overdue,
            @RequestParam(defaultValue = "0")  int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(enrollmentService.search(userId, programId, status, department, overdue, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@enrollmentOwnerChecker.mayRead(#id)")
    @Operation(summary = "Get enrollment details with full content progress list")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> getById(@PathVariable Long id) {
        return ApiResponse.ok(enrollmentService.getById(id));
    }

    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get the current user's own enrollments")
    public ResponseEntity<ApiResponse<List<EnrollmentResponse>>> getMyEnrollments() {
        return ApiResponse.ok(enrollmentService.getMyEnrollments());
    }

    // ── Enroll ───────────────────────────────────────────────

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER','MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    @Operation(summary = "Assign a training program to a single user")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> enroll(
            @Valid @RequestBody EnrollmentRequest req) {
        return ApiResponse.created("User enrolled successfully", enrollmentService.enroll(req));
    }

    @PostMapping("/bulk")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    @Operation(summary = "STEP 4a — Assign a training program to multiple users at once",
               description = """
                   Users already actively enrolled are silently skipped.

                   Enrollments are created with status **ALLOCATED**.

                   After all users are enrolled, call
                   **POST /programs/{programId}/activate** to approve the
                   allocation and make the program live.
                   """)
    public ResponseEntity<ApiResponse<List<EnrollmentResponse>>> bulkEnroll(
            @Valid @RequestBody BulkEnrollmentRequest req) {
        return ApiResponse.created("Bulk enrollment complete", enrollmentService.bulkEnroll(req));
    }

    @PostMapping("/programs/{programId}/approve-allocation")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER','MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    @Operation(summary = "STEP 4b — Approve allocation and activate the program (PLANNED → ACTIVE)",
               description = "After enrollments are created, the manager approves the allocation. " +
                             "This transitions the program to ACTIVE so trainees can start.")
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<Void>> approveAllocation(@PathVariable Long programId) {
        enrollmentService.approveAllocation(programId);
        return ApiResponse.noContent("Allocation approved — program is now ACTIVE");
    }

    // ── Progress reporting ───────────────────────────────────

    @PostMapping("/{id}/start")
    @PreAuthorize("@enrollmentOwnerChecker.check(#id, authentication)")
    @Operation(summary = "Start a training the trainee does on their own",
               description = "Moves it to IN_PROGRESS. A classroom training starts when attendance is marked.")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> start(@PathVariable Long id) {
        return ApiResponse.ok("Training started", enrollmentService.start(id));
    }

    @PostMapping("/{id}/progress")
    @PreAuthorize("@enrollmentOwnerChecker.check(#id, authentication)")
    @Operation(summary = "Report content view progress for the current user",
               description = """
                   Send this after each content interaction:
                   - Set **viewPercent=100** to mark a video as watched
                   - Set **acknowledged=true** to confirm reading a DOCUMENT item
                   - Provide **sessionTimeSeconds** to accumulate time-on-task metrics

                   A self-study training moves to IN_PROGRESS on the first call, and to
                   COMPLETED when all required items are done and no exam or review follows.
                   """)
    public ResponseEntity<ApiResponse<EnrollmentResponse>> updateProgress(
            @PathVariable Long id,
            @Valid @RequestBody ContentProgressRequest req) {
        return ApiResponse.ok("Progress updated", enrollmentService.updateProgress(id, req));
    }

    // ── Waiver & Cancel ──────────────────────────────────────

    @PostMapping("/{id}/waive")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    @Operation(summary = "Grant a training waiver",
               description = "A waived enrollment counts as compliant for reporting purposes.")
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<EnrollmentResponse>> waive(
            @PathVariable Long id,
            @Valid @RequestBody WaiverRequest req) {
        return ApiResponse.ok("Waiver granted", enrollmentService.grantWaiver(id, req));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    @Operation(summary = "Cancel an enrollment",
               description = "Cancelled enrollments do NOT count as compliant.")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> cancel(
            @PathVariable Long id,
            @RequestParam(required = false) String reason) {
        return ApiResponse.ok("Enrollment cancelled", enrollmentService.cancel(id, reason));
    }
}
