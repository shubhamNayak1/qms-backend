package com.qms.module.reports.custom.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.service.AuditLogService;
import com.qms.module.reports.custom.dto.*;
import com.qms.module.reports.custom.entity.CustomReport;
import com.qms.module.reports.custom.repository.CustomReportRepository;
import com.qms.module.reports.export.DynamicExcelExporter;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Phase 4 Stage 11 — CRUD + execute for custom saved reports.
 *
 * Visibility
 *   • SUPER_ADMIN         : everything.
 *   • Owner of the row    : edit, delete, run.
 *   • Row with shared=true: read, run (NOT edit or delete).
 *
 * Audit trail
 *   Every save / delete / run writes an AUDIT entry via AuditLogService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomReportService {

    private final CustomReportRepository repo;
    private final CustomReportCompiler   compiler;
    private final DynamicExcelExporter   xlsx;
    private final AuditLogService        audit;
    private final OrgSecurityService     orgSecurity;

    // ── Field catalog ──────────────────────────────────────────

    public CustomReportFieldsResponse fieldCatalog() {
        List<CustomReportFieldsResponse.Column> cols = CustomReportCompiler.COLUMNS.entrySet().stream()
                .map(e -> CustomReportFieldsResponse.Column.builder()
                        .key(e.getKey()).label(e.getValue()).build())
                .collect(Collectors.toList());
        return CustomReportFieldsResponse.builder()
                .columns(cols)
                .operators(List.of("EQ","NEQ","IN","NOT_IN","LIKE","GT","GTE","LT","LTE","BETWEEN","IS_NULL","IS_NOT_NULL"))
                .defaultLimit(CustomReportCompiler.DEFAULT_ROW_CAP)
                .maxLimit(CustomReportCompiler.HARD_ROW_CAP)
                .build();
    }

    // ── List / get ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CustomReportDto> list() {
        Long uid = SecurityUtils.getCurrentUserId().orElseThrow(() -> AppException.forbidden("No session."));
        List<CustomReport> rows = orgSecurity.isSuperAdmin()
                ? repo.findAllVisible()
                : repo.findVisibleTo(uid);
        return rows.stream().map(r -> CustomReportDto.of(r, compiler.parse(r.getDefinition()))).toList();
    }

    @Transactional(readOnly = true)
    public CustomReportDto get(Long id) {
        CustomReport r = loadForRead(id);
        return CustomReportDto.of(r, compiler.parse(r.getDefinition()));
    }

    // ── Save (create or update) ────────────────────────────────

    @Transactional
    public CustomReportDto save(Long id, SaveCustomReportRequest req) {
        Long uid = SecurityUtils.getCurrentUserId().orElseThrow(() -> AppException.forbidden("No session."));
        String spec = compiler.serialize(req.getDefinition());

        CustomReport row;
        boolean created;
        if (id == null) {
            row = CustomReport.builder()
                    .name(req.getName())
                    .description(req.getDescription())
                    .ownerId(uid)
                    .shared(Boolean.TRUE.equals(req.getShared()))
                    .definition(spec)
                    .build();
            created = true;
        } else {
            row = loadForWrite(id);
            row.setName(req.getName());
            row.setDescription(req.getDescription());
            if (req.getShared() != null) row.setShared(req.getShared());
            row.setDefinition(spec);
            created = false;
        }
        row = repo.save(row);

        audit.record()
                .action(created ? AuditAction.CREATE : AuditAction.UPDATE)
                .module(AuditModule.REPORT)
                .entityType("CustomReport").entityId(row.getId())
                .description((created ? "Custom report created: " : "Custom report updated: ") + row.getName())
                .save();

        return CustomReportDto.of(row, compiler.parse(row.getDefinition()));
    }

    @Transactional
    public void delete(Long id) {
        CustomReport row = loadForWrite(id);
        row.setIsDeleted(true);
        repo.save(row);
        audit.record()
                .action(AuditAction.DELETE)
                .module(AuditModule.REPORT)
                .entityType("CustomReport").entityId(row.getId())
                .description("Custom report deleted: " + row.getName())
                .save();
    }

    // ── Run ────────────────────────────────────────────────────

    /** Preview up to N rows without downloading — for the builder's live panel. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> preview(SavedReportSpec spec, int limit) {
        if (limit <= 0) limit = 50;
        SavedReportSpec clone = SavedReportSpec.builder()
                .columns(spec.getColumns())
                .filters(spec.getFilters())
                .sort(spec.getSort())
                .limit(Math.min(limit, 500))   // preview is always bounded hard
                .build();
        return compiler.execute(compiler.compile(clone));
    }

    public enum Format { XLSX, CSV }

    public record Rendered(byte[] bytes, String mime, String filename) {}

    @Transactional(readOnly = true)
    public Rendered run(Long id, Format fmt) {
        CustomReport r = loadForRead(id);
        SavedReportSpec spec = compiler.parse(r.getDefinition());
        List<Map<String,Object>> rows = compiler.execute(compiler.compile(spec));

        String base = safeFilename(r.getName());
        LocalDate today = LocalDate.now();

        byte[] body;
        String mime;
        String name;
        if (fmt == Format.CSV) {
            body = toCsv(rows);
            mime = "text/csv";
            name = base + "_" + today + ".csv";
        } else {
            body = xlsx.export(rows, r.getName(), null, null);
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            name = base + "_" + today + ".xlsx";
        }

        audit.record()
                .action(AuditAction.DOWNLOAD)
                .module(AuditModule.REPORT)
                .entityType("CustomReport").entityId(r.getId())
                .description("Custom report run (" + fmt + "): " + r.getName()
                        + " · " + rows.size() + " rows")
                .save();

        return new Rendered(body, mime, name);
    }

    // ── Helpers ────────────────────────────────────────────────

    private CustomReport loadForRead(Long id) {
        CustomReport r = repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Report not found: " + id));
        if (orgSecurity.isSuperAdmin()) return r;
        Long uid = SecurityUtils.getCurrentUserId().orElse(null);
        if (uid != null && uid.equals(r.getOwnerId())) return r;
        if (Boolean.TRUE.equals(r.getShared())) return r;
        throw AppException.forbidden("Report not visible.");
    }

    private CustomReport loadForWrite(Long id) {
        CustomReport r = repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Report not found: " + id));
        if (orgSecurity.isSuperAdmin()) return r;
        Long uid = SecurityUtils.getCurrentUserId().orElse(null);
        if (uid != null && uid.equals(r.getOwnerId())) return r;
        throw AppException.forbidden("Only the owner can edit this report.");
    }

    private static String safeFilename(String s) {
        if (s == null) return "report";
        String t = s.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("^_+|_+$", "");
        return t.isEmpty() ? "report" : t;
    }

    private static byte[] toCsv(List<Map<String,Object>> rows) {
        StringBuilder sb = new StringBuilder();
        if (rows.isEmpty()) return sb.toString().getBytes(StandardCharsets.UTF_8);

        List<String> headers = new ArrayList<>(rows.get(0).keySet());
        appendCsvRow(sb, headers.stream().map(h -> (Object) h).toList());
        for (Map<String,Object> row : rows) {
            List<Object> vs = new ArrayList<>(headers.size());
            for (String h : headers) vs.add(row.get(h));
            appendCsvRow(sb, vs);
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void appendCsvRow(StringBuilder sb, List<Object> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) sb.append(',');
            Object v = cells.get(i);
            if (v == null) continue;
            String s = String.valueOf(v);
            boolean quote = s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r");
            if (quote) {
                sb.append('"').append(s.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(s);
            }
        }
        sb.append("\r\n");
    }
}
