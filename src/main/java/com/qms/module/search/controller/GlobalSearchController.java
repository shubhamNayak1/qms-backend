package com.qms.module.search.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.search.dto.GlobalSearchResult;
import com.qms.module.search.service.GlobalSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

/**
 * Block #28 — Cmd/Ctrl-K result endpoint. One call, one bundle, every
 * record type the user picked through the result-type filter.
 */
@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
@Tag(name = "Global search")
@SecurityRequirement(name = "bearerAuth")
public class GlobalSearchController {

    private final GlobalSearchService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Search across every QMS record type and DMS documents")
    public ResponseEntity<ApiResponse<GlobalSearchResult>> search(
            @RequestParam("q") String query,
            @RequestParam(value = "kinds", required = false) Set<String> kinds) {
        return ApiResponse.ok(service.search(query, kinds));
    }
}
