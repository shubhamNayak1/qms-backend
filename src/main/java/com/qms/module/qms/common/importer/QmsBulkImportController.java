package com.qms.module.qms.common.importer;

import com.qms.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * Phase 4 Stage 9E — Bulk XLSX import per QMS module.
 *
 *   POST /api/v1/qms/{recordType}/import   (multipart file=…)
 *   GET  /api/v1/qms/{recordType}/import/template.xlsx
 *
 * recordType: CAPA | DEVIATION | INCIDENT | MARKET_COMPLAINT |
 *             CHANGE_CONTROL | OOS.
 */
@RestController
@RequestMapping("/api/v1/qms/{recordType}/import")
@RequiredArgsConstructor
@Tag(name = "QMS · Bulk importers")
@SecurityRequirement(name = "bearerAuth")
public class QmsBulkImportController {

    private final QmsBulkImportService service;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','QA_HEAD')")
    @Operation(summary = "Bulk-import records from an XLSX. Per-row failures do not stop the import.")
    public ResponseEntity<ApiResponse<QmsBulkImportService.ImportResult>> upload(
            @PathVariable String recordType,
            @RequestPart("file") MultipartFile file) throws IOException {
        var result = service.importXlsx(recordType.toUpperCase(), file.getInputStream());
        return ApiResponse.ok(result);
    }

    @GetMapping("/template.xlsx")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Download an XLSX template with the required header row prefilled.")
    public ResponseEntity<byte[]> template(@PathVariable String recordType) {
        byte[] bytes = service.templateXlsx(recordType.toUpperCase());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + recordType.toLowerCase() + "-import-template.xlsx\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }
}
