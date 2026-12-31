package com.qms.module.lms.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.lms.dto.request.TrainingHistoryImportRequest;
import com.qms.module.lms.dto.response.TrainingHistoryImportResponse;
import com.qms.module.lms.service.TrainingHistoryImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * Phase 4 Stage 8E (TM-35) — DOJ training-history import endpoint.
 */
@RestController
@RequestMapping("/api/v1/lms/history")
@RequiredArgsConstructor
@Tag(name = "LMS — History Import", description = "Backdated DOJ training-history import (TM-35)")
@SecurityRequirement(name = "bearerAuth")
public class TrainingHistoryImportController {

    private final TrainingHistoryImportService service;

    @PostMapping("/import/{userId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','HR_MANAGER','TRAINING_MANAGER','QA_MANAGER') or @orgSecurity.isCurrentUserQaHead()")
    @Operation(summary = "Import pre-system training history for a user",
               description = """
                   Creates one COMPLETED enrollment per record with
                   isBackdated=true and the batchLabel stamped on
                   importedFrom. Unknown program codes are reported in
                   errors; duplicate (user, program) rows are skipped.
                   """)
    public ResponseEntity<ApiResponse<TrainingHistoryImportResponse>> importHistory(
            @PathVariable Long userId,
            @Valid @RequestBody TrainingHistoryImportRequest req) {
        return ApiResponse.ok("History imported", service.importForUser(userId, req));
    }
}
