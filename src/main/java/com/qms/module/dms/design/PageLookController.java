package com.qms.module.dms.design;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.service.DocumentFiles;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/dms/look")
@RequiredArgsConstructor
@Tag(name = "DMS · Page design and stamps")
@SecurityRequirement(name = "bearerAuth")
public class PageLookController {

    private final PageLookService service;

    @GetMapping
    public ResponseEntity<ApiResponse<PageLook.Screen>> get() { return ApiResponse.ok(service.screen()); }

    @PutMapping
    public ResponseEntity<ApiResponse<PageLook.Screen>> save(@Valid @RequestBody PageLook.Change body) { return ApiResponse.ok(service.save(body)); }

    @PostMapping("/sample")
    public ResponseEntity<byte[]> sample(@Valid @RequestBody PageLook.Change body) {
        return DocumentFiles.answer(service.sample(body), "page-sample.pdf", "application/pdf", true, new HttpHeaders());
    }
}
