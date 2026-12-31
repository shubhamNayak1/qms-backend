package com.qms.module.lms.controller;

import com.qms.common.product.ClientStaffOnly;
import com.qms.common.response.ApiResponse;
import com.qms.module.lms.dto.response.AssessmentAttemptResponse;
import com.qms.module.lms.service.AssessmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Exams with written answers wait here until somebody gives points for them. */
@RestController
@RequestMapping("/api/v1/lms/exam-marking")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN','TRAINING_MANAGER','QA_MANAGER') or @orgSecurity.isCurrentUserQaHead()")
@Tag(name = "LMS — Exam marking")
@SecurityRequirement(name = "bearerAuth")
public class ExamMarkingController {

    private final AssessmentService assessments;

    public record Marks(Map<Long, Integer> points, String comments) {}

    @GetMapping
    @Operation(summary = "Exams that wait to be marked, oldest first")
    public ResponseEntity<ApiResponse<List<AssessmentService.ToMark>>> waiting() {
        return ApiResponse.ok(assessments.toMark());
    }

    @PostMapping("/{attemptId}")
    @Operation(summary = "Give points for the written answers; the result follows from the pass score")
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<AssessmentAttemptResponse>> mark(@PathVariable Long attemptId, @RequestBody Marks marks) {
        return ApiResponse.ok("Exam marked", assessments.mark(attemptId, marks.points(), marks.comments()));
    }
}
