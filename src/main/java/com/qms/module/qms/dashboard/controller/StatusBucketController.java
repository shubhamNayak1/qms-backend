package com.qms.module.qms.dashboard.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.dashboard.service.StatusBucketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/qms/dashboard")
@RequiredArgsConstructor
@Tag(name = "QMS · Dashboard status buckets")
@SecurityRequirement(name = "bearerAuth")
public class StatusBucketController {

    private final StatusBucketService service;

    @GetMapping("/buckets/{recordType}")
    @PreAuthorize("@qmsAccess.seesAny() or hasAuthority('REPORT_VIEW')")
    @Operation(summary = "Status-bucket counts for one record type (CAPA / DEVIATION / ...)")
    public ResponseEntity<ApiResponse<Map<String, Long>>> forOne(
            @PathVariable String recordType,
            @RequestParam(defaultValue = "mine") String scope) {
        return ApiResponse.ok(service.bucketsFor(recordType, scope));
    }

    @GetMapping("/buckets")
    @PreAuthorize("@qmsAccess.seesAny() or hasAuthority('REPORT_VIEW')")
    @Operation(summary = "Status-bucket counts for all 5 QMS record types in one call")
    public ResponseEntity<ApiResponse<Map<String, Map<String, Long>>>> all(
            @RequestParam(defaultValue = "mine") String scope) {
        return ApiResponse.ok(service.bucketsAllModules(scope));
    }
}
