package com.qms.module.dms.written;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.dto.response.DocumentResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Documents written in the application. The service checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/written")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class WrittenController {

    private final WrittenService service;

    @PostMapping
    public ResponseEntity<ApiResponse<DocumentResponse>> create(@Valid @RequestBody WrittenService.New w) { return ApiResponse.created("Document saved as a draft", service.create(w)); }

    @PostMapping("/{id}/new-version")
    public ResponseEntity<ApiResponse<DocumentResponse>> newVersion(@PathVariable Long id, @Valid @RequestBody WrittenService.New w) { return ApiResponse.created("New version saved as a draft", service.newVersion(id, w)); }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<WrittenService.Text>> read(@PathVariable Long id) { return ApiResponse.ok(service.read(id)); }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<DocumentResponse>> change(@PathVariable Long id, @Valid @RequestBody WrittenService.Change c) { return ApiResponse.ok("Text saved", service.change(id, c)); }

    @PostMapping("/preview")
    public ResponseEntity<byte[]> preview(@Valid @RequestBody WrittenService.Preview p) { return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(service.preview(p)); }
}
