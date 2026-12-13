package com.qms.module.lms.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.lms.service.TrainingCalendarService;
import com.qms.module.lms.service.TrainingCalendarService.MonthResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * Phase 4 Stage 8B (TM-30) — training-calendar endpoint.
 *
 * Serves the dashboard month view. One month per call keeps the
 * payload bounded; the client calls back with next / previous
 * (year, month) to paginate.
 */
@RestController
@RequestMapping("/api/v1/lms/calendar")
@RequiredArgsConstructor
@Tag(name = "LMS — Calendar", description = "Monthly training session calendar (TM-30)")
@SecurityRequirement(name = "bearerAuth")
public class TrainingCalendarController {

    private final TrainingCalendarService service;

    @GetMapping("/month")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Scheduled training sessions grouped by date for one calendar month")
    public ResponseEntity<ApiResponse<MonthResponse>> month(
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {
        LocalDate today = LocalDate.now();
        int y = year  != null ? year  : today.getYear();
        int m = month != null ? month : today.getMonthValue();
        return ApiResponse.ok(service.month(y, m));
    }
}
