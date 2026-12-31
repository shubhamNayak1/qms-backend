package com.qms.module.qms.overview;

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
@Tag(name = "Dashboard insights", description = "Trends and ageing of quality records")
@SecurityRequirement(name = "bearerAuth")
public class QmsInsightsController {

    private final QmsInsightsService service;

    @GetMapping("/insights")
    @PreAuthorize("@qmsAccess.seesAny()")
    @Operation(summary = "QMS trends and KPIs for the dashboard",
               description = "Site-wide for QA / RA / Site Head / admins, otherwise the user's department.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> insights(
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String department) {
        return ApiResponse.ok(service.insights(module, department));
    }

    @GetMapping("/worklist")
    @PreAuthorize("@qmsAccess.seesAny()")
    @Operation(summary = "Per-record deadline, age and next actor for one QMS module",
               description = "Keyed by record id; used to enrich the module list (Due, Waiting on, My queue).")
    public ResponseEntity<ApiResponse<Map<String, Object>>> worklist(@RequestParam String module) {
        return ApiResponse.ok(service.worklist(module));
    }
}
