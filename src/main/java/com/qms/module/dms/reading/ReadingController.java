package com.qms.module.dms.reading;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.dto.request.ReasonRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** ReadingService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/documents/{id}/reading")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ReadingController {

    private final ReadingService service;

    @GetMapping
    public ResponseEntity<ApiResponse<ReadingService.View>> of(@PathVariable Long id) { return ApiResponse.ok(service.of(id)); }

    @PostMapping
    public ResponseEntity<ApiResponse<ReadingService.View>> add(@PathVariable Long id, @Valid @RequestBody ReadingService.Add body) { return ApiResponse.ok("Added", service.add(id, body)); }

    @PostMapping("/{ruleId}/end")
    public ResponseEntity<ApiResponse<ReadingService.View>> end(@PathVariable Long id, @PathVariable Long ruleId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok("Ended", service.end(id, ruleId, body.getReason()));
    }
}
