package com.qms.module.dms.place;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.service.DocumentFiles;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** PlaceService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/places")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class PlaceController {

    private final PlaceService service;

    @GetMapping
    public ResponseEntity<ApiResponse<List<PlaceService.View>>> all() { return ApiResponse.ok(service.all()); }

    @GetMapping("/code/{code}")
    public ResponseEntity<ApiResponse<PlaceService.View>> byCode(@PathVariable String code) { return ApiResponse.ok(service.byCode(code)); }

    @PostMapping
    public ResponseEntity<ApiResponse<PlaceService.View>> add(@Valid @RequestBody PlaceService.Save body) { return ApiResponse.created("Place added", service.add(body)); }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<PlaceService.View>> change(@PathVariable Long id, @Valid @RequestBody PlaceService.Save body) { return ApiResponse.ok("Place saved", service.change(id, body)); }

    @GetMapping("/{id}/label")
    public ResponseEntity<byte[]> label(@PathVariable Long id) {
        return DocumentFiles.answer(service.label(id), service.nameOf(id) + " QR code.pdf", "application/pdf", false, new HttpHeaders());
    }
}
