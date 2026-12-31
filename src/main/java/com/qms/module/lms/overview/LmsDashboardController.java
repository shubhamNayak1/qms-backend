package com.qms.module.lms.overview;

import com.qms.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
@Tag(name = "Dashboard insights", description = "Training of a department")
@SecurityRequirement(name = "bearerAuth")
public class LmsDashboardController {

    private final LmsDashboardService service;

    @GetMapping("/team-training")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Training status of the caller's department team (HOD)",
               description = "Per-member assigned / completed / overdue counts and the open assignments.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> teamTraining() {
        return ApiResponse.ok(service.teamTraining());
    }
}
