package com.qms.module.dashboard.insights;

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
@Tag(name = "Dashboard insights", description = "Trends, ageing and the personal / team calendar")
@SecurityRequirement(name = "bearerAuth")
public class DashboardInsightsController {

    private final DashboardInsightsService service;

    @GetMapping("/insights")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "QMS trends and KPIs for the dashboard",
               description = "Site-wide for QA / RA / Site Head / admins, otherwise the user's department.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> insights(
            @RequestParam(required = false) String module) {
        return ApiResponse.ok(service.insights(module));
    }

    @GetMapping("/worklist")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Per-record deadline, age and next actor for one QMS module",
               description = "Keyed by record id; used to enrich the module list (Due, Waiting on, My queue).")
    public ResponseEntity<ApiResponse<Map<String, Object>>> worklist(@RequestParam String module) {
        return ApiResponse.ok(service.worklist(module));
    }

    @GetMapping("/team-training")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Training status of the caller's department team (HOD)",
               description = "Per-member assigned / completed / overdue counts and the open assignments.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> teamTraining() {
        return ApiResponse.ok(service.teamTraining());
    }

    @GetMapping("/calendar")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Personal calendar of open deadlines",
               description = "The user's own actions, records, training and checks; an HOD also gets the team's.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> calendar() {
        return ApiResponse.ok(service.calendar());
    }
}
