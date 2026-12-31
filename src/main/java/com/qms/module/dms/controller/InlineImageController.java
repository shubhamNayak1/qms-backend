package com.qms.module.dms.controller;

import com.qms.common.product.PartOf;
import com.qms.common.response.ApiResponse;
import com.qms.module.dms.service.InlineImages;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * Pictures inside the rich-text fields of QMS records. They are no DMS documents:
 * no number, no versions, no approval. The text keeps the address this returns.
 */
@RestController
@RequestMapping("/api/v1/dms/inline-images")
@RequiredArgsConstructor
@Tag(name = "DMS Inline Images", description = "Upload and serve pictures inside rich-text fields")
@SecurityRequirement(name = "bearerAuth")
@PartOf({})
public class InlineImageController {

    private final InlineImages images;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Upload a picture for a rich-text field")
    public ResponseEntity<ApiResponse<Map<String, String>>> upload(@RequestPart("file") MultipartFile file) {
        return ApiResponse.ok("Uploaded", Map.of("url", InlineImages.PATH + images.store(file)));
    }

    /** The key has slashes in it, so it is the whole rest of the address. */
    @GetMapping("/{*key}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "One picture of a rich-text field")
    public ResponseEntity<byte[]> serve(@PathVariable String key) {
        InlineImages.Picture p = images.read(key.substring(1));
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(p.mimeType())).body(p.bytes());
    }
}
