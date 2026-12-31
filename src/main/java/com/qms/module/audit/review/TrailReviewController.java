package com.qms.module.audit.review;

import com.qms.common.product.ClientStaffOnly;
import com.qms.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Sign-offs of the audit trail. They can be added and read, never changed. */
@RestController
@RequestMapping("/api/v1/audit/reviews")
@RequiredArgsConstructor
public class TrailReviewController {

    private final TrailReviewService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','AUDITOR') or @orgSecurity.isCurrentUserQaHead() or hasAnyAuthority('AUDIT_VIEW','AUDIT_REVIEW')")
    public ResponseEntity<ApiResponse<List<TrailReview>>> all() { return ApiResponse.ok(service.all()); }

    @PostMapping
    @ClientStaffOnly
    @PreAuthorize("hasAuthority('AUDIT_REVIEW')")
    public ResponseEntity<ApiResponse<TrailReview>> sign(@Valid @RequestBody TrailReviewService.Sign body) { return ApiResponse.ok("Review signed", service.sign(body)); }
}
