package com.qms.module.dms.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.dto.request.ReasonRequest;
import com.qms.module.dms.entity.DocumentNumber;
import com.qms.module.dms.service.DocumentNumberService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Reserved, used and cancelled document numbers. DocumentNumberService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/numbers")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class DocumentNumberController {

    private final DocumentNumberService service;

    public record Reserve(@NotBlank(message = "Choose the document type") String category, String department,
                          @NotBlank(message = "Write what the number is for") @Size(max = 300) String purpose) {}

    @GetMapping
    public ResponseEntity<ApiResponse<List<DocumentNumber>>> all() { return ApiResponse.ok(service.register()); }

    @PostMapping
    public ResponseEntity<ApiResponse<DocumentNumber>> reserve(@Valid @RequestBody Reserve body) {
        return ApiResponse.ok("Number reserved", service.reserve(body.category(), body.department(), body.purpose()));
    }

    @PostMapping("/{number}/cancel")
    public ResponseEntity<ApiResponse<DocumentNumber>> cancel(@PathVariable String number, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok("Number cancelled", service.cancel(number, body.getReason()));
    }
}
