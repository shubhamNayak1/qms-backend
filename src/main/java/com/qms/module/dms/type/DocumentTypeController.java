package com.qms.module.dms.type;

import com.qms.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Document types. Everyone reads them; changing them needs "Document Settings". */
@RestController
@RequestMapping("/api/v1/dms/types")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class DocumentTypeController {

    private final DocumentTypeService service;

    @GetMapping
    public ResponseEntity<ApiResponse<List<DocumentTypeService.View>>> all() { return ApiResponse.ok(service.all()); }

    @PostMapping
    public ResponseEntity<ApiResponse<DocumentTypeService.View>> add(@Valid @RequestBody DocumentTypeService.View type) {
        return ApiResponse.ok("Type added", service.add(type));
    }

    @PutMapping("/{code}")
    public ResponseEntity<ApiResponse<DocumentTypeService.View>> change(@PathVariable String code, @Valid @RequestBody DocumentTypeService.View type) {
        return ApiResponse.ok("Type saved", service.change(code, type));
    }
}
