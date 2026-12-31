package com.qms.module.reports.custom.service;

import com.qms.common.product.Products;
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
    private final ReportSources          sources;
    private final Products               products;
    private final com.qms.module.user.repository.UserRepository userRepository;

    // ── Field catalog ──────────────────────────────────────────

    @Transactional(readOnly = true)
    public CustomReportFieldsResponse fieldCatalog() {
        ReportSources.Caller caller = sources.caller();
        List<CustomReportFieldsResponse.SourceInfo> infos = new ArrayList<>();
        List<CustomReportFieldsResponse.Column> qmsCols = List.of();
        for (ReportSources.Source src : ReportSources.all()) {
            var scope = sources.scope(src, caller);
            if (scope.isEmpty()) continue;   // caller may not use this report type
            Map<String, List<String>> values;
            try { values = compiler.distinctValues(src, scope.get()); }
            catch (Exception ex) { values = Map.of(); }
            List<CustomReportFieldsResponse.Column> cols = new ArrayList<>();
            for (ReportSources.Col c : src.columns().values()) {
                List<String> options = c.pick() ? values.getOrDefault(c.key(), List.of()) : null;
                cols.add(CustomReportFieldsResponse.Column.builder()
                        .key(c.key()).label(c.label()).type(c.type().name()).options(options).build());
            }
            if ("QMS".equals(src.key())) qmsCols = cols;
            infos.add(CustomReportFieldsResponse.SourceInfo.builder()
                    .key(src.key()).label(src.label()).area(src.area()).description(src.description())
                    .columns(cols).defaultColumns(src.defaultColumns()).defaultSort(src.defaultSort()).build());
        }
        return CustomReportFieldsResponse.builder()
                .columns(qmsCols)
                .sources(infos)
                .operators(List.of("EQ","NEQ","IN","NOT_IN","LIKE","GT","GTE","LT","LTE","BETWEEN","IS_NULL","IS_NOT_NULL"))
                .defaultLimit(CustomReportCompiler.DEFAULT_ROW_CAP)
                .maxLimit(CustomReportCompiler.HARD_ROW_CAP)
                .build();
    }

    /** The caller's row rule for this spec's source; 403 when they may not use it. */
    private ReportSources.Scope scopeFor(SavedReportSpec spec) {
        ReportSources.Source src = compiler.source(spec);
        products.requireArea(src.key());
        return sources.scope(src, sources.caller())
                .orElseThrow(() -> AppException.forbidden("You don't have access to " + src.label() + " reports."));
    }

    // ── List / get ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<CustomReportDto> list() {
        Long uid = SecurityUtils.getCurrentUserId().orElseThrow(() -> AppException.forbidden("No session."));
        boolean superAdmin = orgSecurity.isSuperAdmin();
        List<CustomReport> rows = superAdmin ? repo.findAllVisible() : repo.findVisibleTo(uid);   // newest first
        Map<Long, String> names = new HashMap<>();
        Set<Long> owners = rows.stream().map(CustomReport::getOwnerId).filter(Objects::nonNull).collect(Collectors.toSet());
        userRepository.findAllById(owners).forEach(u -> {
            String n = ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
            names.put(u.getId(), n.isEmpty() ? u.getUsername() : n);
        });
        return rows.stream().filter(this::isHere).map(r -> {
            CustomReportDto d = CustomReportDto.of(r, compiler.parse(r.getDefinition()));
            d.setOwnerName(names.getOrDefault(r.getOwnerId(), r.getCreatedBy()));
            d.setCanEdit(superAdmin || uid.equals(r.getOwnerId()));
            return d;
        }).toList();
    }

    @Transactional(readOnly = true)
    public CustomReportDto get(Long id) {
        CustomReport r = loadForRead(id);
        return CustomReportDto.of(r, compiler.parse(r.getDefinition()));
    }

    /** A report about a product that is off stays saved, but is not listed or run. */
    private boolean isHere(CustomReport r) {
        var src = ReportSources.get(compiler.parse(r.getDefinition()).getSource());
        return src == null || products.hasArea(src.key());
    }

    /** The same for a report someone gets by subscription. */
    @Transactional(readOnly = true)
    public boolean isHere(Long reportId) {
        return reportId == null || repo.findById(reportId).map(this::isHere).orElse(true);
    }

    // ── Save (create or update) ────────────────────────────────

    @Transactional
    public CustomReportDto save(Long id, SaveCustomReportRequest req) {
        Long uid = SecurityUtils.getCurrentUserId().orElseThrow(() -> AppException.forbidden("No session."));
        scopeFor(req.getDefinition());   // may this person build this kind of report?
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

    /** Reports are never deleted: a disabled report stays in its owner's list and can be enabled again. */
    @Transactional
    public void setDisabled(Long id, boolean disabled) {
        CustomReport row = repo.findById(id)
                .orElseThrow(() -> AppException.notFound("Report not found: " + id));
        Long uid = SecurityUtils.getCurrentUserId().orElse(null);
        if (!orgSecurity.isSuperAdmin() && (uid == null || !uid.equals(row.getOwnerId())))
            throw AppException.forbidden("Only the owner can disable or enable this report.");
        row.setIsDeleted(disabled);
        repo.save(row);
        audit.record()
                .action(disabled ? AuditAction.DISABLE : AuditAction.ENABLE)
                .module(AuditModule.REPORT)
                .entityType("CustomReport").entityId(row.getId())
                .description("Custom report " + (disabled ? "disabled" : "enabled") + ": " + row.getName())
                .save();
    }

    // ── Run ────────────────────────────────────────────────────

    /** Preview up to N rows without downloading — for the builder's live panel. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> preview(SavedReportSpec spec, int limit) {
        if (limit <= 0) limit = 50;
        SavedReportSpec clone = SavedReportSpec.builder()
                .source(spec.getSource())
                .columns(spec.getColumns())
                .filters(spec.getFilters())
                .sort(spec.getSort())
                .limit(Math.min(limit, 500))   // preview is always bounded hard
                .build();
        return compiler.execute(compiler.compile(clone, scopeFor(clone)));
    }

    public enum Format { XLSX, CSV }

    public record Rendered(byte[] bytes, String mime, String filename) {}

    // Not read-only: every run writes an audit entry, and an INSERT inside a
    // read-only transaction made every download fail (rolled back).
    @Transactional
    public Rendered run(Long id, Format fmt) {
        CustomReport r = loadForRead(id);
        SavedReportSpec spec = compiler.parse(r.getDefinition());
        // Rows follow the access of the person running it, not the owner's.
        List<Map<String,Object>> rows = compiler.execute(compiler.compile(spec, scopeFor(spec)));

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
                .orElseThrow(() -> AppException.notFound("Report not found or disabled: " + id));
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
