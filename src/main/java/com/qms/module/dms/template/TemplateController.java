package com.qms.module.dms.template;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.service.DocumentFiles;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/** TemplateService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/templates")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class TemplateController {

    private final TemplateService service;

    public record Use(boolean active) {}

    @GetMapping
    public ResponseEntity<ApiResponse<List<TemplateService.View>>> all() { return ApiResponse.ok(service.all()); }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<TemplateService.View>> add(@RequestPart("file") MultipartFile file, @RequestParam String name, @RequestParam(required = false) String category) {
        return ApiResponse.created("Template added", service.add(file, name, category));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<TemplateService.View>> use(@PathVariable Long id, @RequestBody Use body) { return ApiResponse.ok(service.use(id, body.active())); }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable Long id, @RequestParam(required = false) String title, @RequestParam(required = false) String number,
                                       @RequestParam(required = false) String department) {
        TemplateService.Filled f = service.file(id, title, number, department);
        return DocumentFiles.answer(f.bytes(), f.name(), f.mimeType(), false, new HttpHeaders());
    }
}
