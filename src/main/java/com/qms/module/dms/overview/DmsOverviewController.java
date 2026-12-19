package com.qms.module.dms.overview;

import com.qms.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/dms/overview")
@RequiredArgsConstructor
public class DmsOverviewController {

    private final DmsOverviewService service;

    /** Personal work queues + library summary; manager sections only for document control / QA. */
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Map<String, Object>>> overview() {
        return ApiResponse.ok(service.overview());
    }
}
