package com.qms.module.qms.common.controller;

import com.qms.common.exception.AppException;
import com.qms.module.qms.common.export.QmsGridExportService;
import com.qms.module.qms.common.export.QmsGridExportService.Format;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/qms/{recordType}/export")
@RequiredArgsConstructor
@Tag(name = "QMS · Grid export (PDF / XLSX / CSV)")
@SecurityRequirement(name = "bearerAuth")
public class QmsGridExportController {

    private final QmsGridExportService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Export the record-grid in PDF / XLSX / CSV. scope=mine|all (default mine). "
                       + "Needs the Export permission.")
    public ResponseEntity<byte[]> export(
            @PathVariable String recordType,
            @RequestParam(defaultValue = "xlsx") String format,
            @RequestParam(defaultValue = "mine") String scope,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search) {

        Format fmt;
        try {
            fmt = Format.valueOf(format.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw AppException.badRequest("Unknown format: " + format + " (pdf|xlsx|csv)");
        }

        byte[] bytes = service.export(recordType, scope, fmt, status, search);
        MediaType mt = switch (fmt) {
            case PDF  -> MediaType.APPLICATION_PDF;
            case XLSX -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case CSV  -> MediaType.parseMediaType("text/csv");
        };
        String fname = service.filename(recordType, fmt);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fname + "\"")
                .contentType(mt)
                .body(bytes);
    }
}
