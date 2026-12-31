package com.qms.module.reports.trends.controller;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.response.ApiResponse;
import com.qms.module.reports.trends.dto.TrendResponse;
import com.qms.module.reports.trends.service.TrendService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/reports/trends")
@RequiredArgsConstructor
@Tag(name = "Reports · Trends")
@SecurityRequirement(name = "bearerAuth")
@PartOf(Product.QMS)
public class TrendController {

    private final TrendService service;

    @GetMapping("/{view}")
    @PreAuthorize("@qmsAccess.seesAny() or hasAuthority('REPORT_VIEW')")
    @Operation(summary = "Trend series for one of the 9 QMS sub-views",
            description = "view ∈ {capa, deviation, incident, change_control, market_complaint, "
                        + "audit_schedule, oos, oot, recall}. bucket ∈ {month, week}. "
                        + "Defaults: from = 11 months ago, to = today, bucket = month.")
    public ResponseEntity<ApiResponse<TrendResponse>> trend(
            @PathVariable String view,
            @RequestParam(required = false) @Parameter(description = "yyyy-MM-dd")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @Parameter(description = "yyyy-MM-dd")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false, defaultValue = "month") String bucket) {
        return ApiResponse.ok(service.trend(view, from, to, bucket));
    }
}
