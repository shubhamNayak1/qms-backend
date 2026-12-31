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
@Tag(name = "Dashboard insights", description = "The personal / team calendar")
@SecurityRequirement(name = "bearerAuth")
public class DashboardCalendarController {

    private final DashboardCalendarService service;

    @GetMapping("/calendar")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Personal calendar of open deadlines",
               description = "The user's own actions, records, training and checks; an HOD also gets the team's.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> calendar() {
        return ApiResponse.ok(service.calendar());
    }
}
