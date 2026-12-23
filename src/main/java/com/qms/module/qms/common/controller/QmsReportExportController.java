package com.qms.module.qms.common.controller;

import com.qms.common.exception.AppException;
import com.qms.module.qms.common.export.QmsReportExportService;
import com.qms.module.qms.common.export.QmsReportExportService.Format;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * Phase 4 Stage 9C — Named reports per QMS module:
 *   LOG     — chronological change-log for a module.
 *   SUMMARY — counts by status / category / priority + top-10 open.
 *
 * Grid dump still lives at /api/v1/qms/{recordType}/export.
 */
@RestController
@RequestMapping("/api/v1/qms/{recordType}/reports")
@RequiredArgsConstructor
@Tag(name = "QMS · Log + Summary reports")
@SecurityRequirement(name = "bearerAuth")
public class QmsReportExportController {

    private final QmsReportExportService service;
    private final com.qms.module.qms.common.access.QmsAccess access;

    @GetMapping("/log")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Chronological change-log report (PDF / XLSX / CSV). "
                       + "Optional from/to dates (ISO yyyy-MM-dd); default last 90 days.")
    public ResponseEntity<byte[]> log(
            @PathVariable String recordType,
            @RequestParam(defaultValue = "xlsx") String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        access.requireExport(recordType);
        Format fmt = parseFormat(format);
        byte[] bytes = service.exportLog(recordType, from, to, fmt);
        return respond(bytes, fmt, service.filename(
                recordType, QmsReportExportService.Report.LOG, fmt));
    }

    @GetMapping("/summary")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Aggregate summary report (PDF / XLSX / CSV): counts by status / "
                       + "category / priority + oldest 10 open records.")
    public ResponseEntity<byte[]> summary(
            @PathVariable String recordType,
            @RequestParam(defaultValue = "pdf") String format) {
        access.requireExport(recordType);
        Format fmt = parseFormat(format);
        byte[] bytes = service.exportSummary(recordType, fmt);
        return respond(bytes, fmt, service.filename(
                recordType, QmsReportExportService.Report.SUMMARY, fmt));
    }

    private static Format parseFormat(String f) {
        try { return Format.valueOf(f.toUpperCase()); }
        catch (IllegalArgumentException ex) {
            throw AppException.badRequest("Unknown format: " + f + " (pdf|xlsx|csv)");
        }
    }

    private static ResponseEntity<byte[]> respond(byte[] bytes, Format fmt, String filename) {
        MediaType mt = switch (fmt) {
            case PDF  -> MediaType.APPLICATION_PDF;
            case XLSX -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case CSV  -> MediaType.parseMediaType("text/csv");
        };
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(mt)
                .body(bytes);
    }
}
