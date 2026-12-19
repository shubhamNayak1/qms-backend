package com.qms.module.qms.common.export;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Phase 4 Stage 9C — Log + Summary named reports per QMS module.
 *
 * Distinct from {@link QmsGridExportService} (which dumps the record
 * grid). These two named reports are what pharma QA leads actually
 * ask for every month:
 *
 *   LOG     — chronological event log for the recordType, drawn from
 *             the Stage 1D change-log table. Date / record / actor /
 *             field / old → new / reason. Lives next to the per-record
 *             Audit tab but scoped to a whole module and a date range.
 *
 *   SUMMARY — aggregation: counts by status, category, priority,
 *             month, and the top-10 slowest-closing records. One-page
 *             dashboard the QA head prints for monthly review.
 *
 * Both formats: PDF / XLSX / CSV. Watermark on PDF via the shared
 * {@link PdfWatermark}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QmsReportExportService {

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint");

    private static final DateTimeFormatter TS_SHORT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    @PersistenceContext
    private EntityManager em;

    private final OrgSecurityService orgSecurity;
    // Phase 4 Stage 9G — admin-editable PDF template per module.
    private final com.qms.module.admin.pdftemplate.service.PdfTemplateService pdfTemplateService;

    @Value("${qms.pdf.watermark-enabled:true}")
    private boolean watermarkEnabled;

    public enum Format { PDF, XLSX, CSV }
    public enum Report { LOG, SUMMARY }

    // ─── Public entry points ──────────────────────────────────

    /**
     * Chronological change-log for every record of {@code recordType}
     * in [from, to]. Null bounds default to last-90-days through now.
     */
    @Transactional(readOnly = true)
    public byte[] exportLog(String recordType, LocalDate from, LocalDate to, Format format) {
        requireTable(recordType);
        LocalDate dFrom = from != null ? from : LocalDate.now().minusDays(90);
        LocalDate dTo   = to   != null ? to   : LocalDate.now();

        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                "SELECT changed_at, record_number, change_kind, field_label, "
              + "       old_value, new_value, changed_by_name, reason "
              + "  FROM qms_record_change_log "
              + " WHERE is_deleted = FALSE "
              + "   AND record_type = :rt "
              + "   AND changed_at >= :from AND changed_at < :to "
              + " ORDER BY changed_at ASC")
                .setParameter("rt",   recordType.toUpperCase())
                .setParameter("from", dFrom.atStartOfDay())
                .setParameter("to",   dTo.plusDays(1).atStartOfDay())
                .getResultList();

        List<String> cols = List.of(
                "Changed at", "Record #", "Kind", "Field",
                "Old value", "New value", "Actor", "Reason");

        List<List<String>> stringRows = rows.stream().map(r -> List.of(
                fmtTs(r[0]), str(r[1]), str(r[2]), str(r[3]),
                trim(str(r[4]), 80), trim(str(r[5]), 80),
                str(r[6]), trim(str(r[7]), 80)
        )).toList();

        return writeTable(format, recordType,
                recordType + " · Change-log report (" + dFrom + " → " + dTo + ")",
                cols, stringRows);
    }

    /**
     * Aggregate summary for a recordType — counts by status / category
     * / priority, plus the top-10 slowest-closing open records.
     */
    @Transactional(readOnly = true)
    public byte[] exportSummary(String recordType, Format format) {
        String table = requireTable(recordType);

        List<Section> sections = new ArrayList<>();
        sections.add(new Section("By status",
                List.of("Status", "Count"), groupCount(table, "status")));
        sections.add(new Section("By category",
                List.of("Category", "Count"), groupCount(table, "category")));
        sections.add(new Section("By priority",
                List.of("Priority", "Count"), groupCount(table, "priority")));
        sections.add(new Section("Open records — oldest first (top 10)",
                List.of("Record #", "Status", "Assignee", "Days open"),
                oldestOpen(table)));

        return writeSummary(format, recordType, recordType + " · Summary report", sections);
    }

    public String filename(String recordType, Report report, Format format) {
        String ext = switch (format) {
            case PDF -> "pdf"; case XLSX -> "xlsx"; case CSV -> "csv"; };
        return recordType.toLowerCase() + "-" + report.name().toLowerCase() + "." + ext;
    }

    // ─── Aggregations ─────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private List<List<String>> groupCount(String table, String column) {
        List<Object[]> rows = em.createNativeQuery(
                "SELECT COALESCE(NULLIF(" + column + ", ''), '— unspecified —') AS k, "
              + "       COUNT(*) AS n "
              + "  FROM " + table
              + " WHERE is_deleted = FALSE "
              + " GROUP BY k "
              + " ORDER BY n DESC")
                .getResultList();
        return rows.stream().map(r -> List.of(str(r[0]), str(r[1]))).toList();
    }

    @SuppressWarnings("unchecked")
    private List<List<String>> oldestOpen(String table) {
        List<Object[]> rows = em.createNativeQuery(
                "SELECT record_number, status, assigned_to_name, "
              + "       CAST(EXTRACT(DAY FROM (NOW() - created_at)) AS INTEGER) "
              + "  FROM " + table
              + " WHERE is_deleted = FALSE "
              + "   AND closed_date IS NULL "
              + " ORDER BY created_at ASC "
              + " LIMIT 10")
                .getResultList();
        return rows.stream().map(r -> List.of(
                str(r[0]), str(r[1]), str(r[2]), str(r[3]))).toList();
    }

    // ─── Writers ──────────────────────────────────────────────

    private byte[] writeTable(Format format, String recordType, String title,
                              List<String> cols, List<List<String>> rows) {
        try {
            return switch (format) {
                case PDF  -> toPdf(recordType, title, List.of(new Section(null, cols, rows)));
                case XLSX -> toXlsx(title, List.of(new Section(null, cols, rows)));
                case CSV  -> toCsv(cols, rows);
            };
        } catch (IOException ioe) {
            throw AppException.internalError("Export failed: " + ioe.getMessage());
        }
    }

    private byte[] writeSummary(Format format, String recordType, String title, List<Section> sections) {
        try {
            return switch (format) {
                case PDF  -> toPdf(recordType, title, sections);
                case XLSX -> toXlsx(title, sections);
                case CSV  -> toCsvSections(sections);
            };
        } catch (IOException ioe) {
            throw AppException.internalError("Export failed: " + ioe.getMessage());
        }
    }

    private byte[] toPdf(String recordType, String title, List<Section> sections) throws IOException {
        // Phase 4 Stage 9G — admin-editable PDF template for this module.
        var tpl = pdfTemplateService.resolve(recordType);
        try (ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 36, 36, 56, 36);
            PdfWriter writer = PdfWriter.getInstance(doc, buf);
            if (watermarkEnabled) {
                String viewer = orgSecurity.currentUser().map(User::getUsername).orElse("SYSTEM");
                writer.setPageEvent(new PdfWatermark(viewer));
            }
            doc.open();
            Font titleFont   = new Font(Font.HELVETICA, 14, Font.BOLD, new Color(33, 33, 33));
            Font subtitleFont = new Font(Font.HELVETICA, 10, Font.ITALIC, new Color(96, 96, 96));
            Font sectionFont = new Font(Font.HELVETICA, 11, Font.BOLD, new Color(63, 81, 181));
            Font headerFont  = new Font(Font.HELVETICA, 9,  Font.BOLD, Color.WHITE);
            Font cellFont    = new Font(Font.HELVETICA, 9,  Font.NORMAL, new Color(33, 33, 33));
            Font footerFont  = new Font(Font.HELVETICA, 8,  Font.NORMAL, new Color(120, 120, 120));

            // Cover page (optional, admin-controlled per module).
            if (Boolean.TRUE.equals(tpl.getIncludeCover())
                    && tpl.getCoverTitle() != null && !tpl.getCoverTitle().isBlank()) {
                Paragraph cover = new Paragraph(tpl.getCoverTitle(),
                        new Font(Font.HELVETICA, 22, Font.BOLD, new Color(33, 33, 33)));
                cover.setAlignment(Element.ALIGN_CENTER);
                cover.setSpacingBefore(80f);
                cover.setSpacingAfter(16f);
                doc.add(cover);
                if (tpl.getCoverSubtitle() != null && !tpl.getCoverSubtitle().isBlank()) {
                    Paragraph sub = new Paragraph(tpl.getCoverSubtitle(), subtitleFont);
                    sub.setAlignment(Element.ALIGN_CENTER);
                    doc.add(sub);
                }
                doc.newPage();
            }

            // Header line (admin-editable).
            if (tpl.getHeaderLine() != null && !tpl.getHeaderLine().isBlank()) {
                Paragraph h = new Paragraph(tpl.getHeaderLine(), subtitleFont);
                h.setSpacingAfter(6f);
                doc.add(h);
            }

            Paragraph t = new Paragraph(title, titleFont);
            t.setSpacingAfter(10f);
            doc.add(t);

            for (Section s : sections) {
                if (s.heading != null) {
                    Paragraph h = new Paragraph(s.heading, sectionFont);
                    h.setSpacingBefore(10f);
                    h.setSpacingAfter(4f);
                    doc.add(h);
                }
                PdfPTable tbl = new PdfPTable(s.cols.size());
                tbl.setWidthPercentage(100f);
                tbl.setHeaderRows(1);
                for (String c : s.cols) {
                    PdfPCell hc = new PdfPCell(new Phrase(c, headerFont));
                    hc.setBackgroundColor(new Color(63, 81, 181));
                    hc.setHorizontalAlignment(Element.ALIGN_LEFT);
                    hc.setPadding(5f);
                    tbl.addCell(hc);
                }
                boolean alt = false;
                for (List<String> row : s.rows) {
                    for (String v : row) {
                        PdfPCell c = new PdfPCell(new Phrase(v == null ? "" : v, cellFont));
                        c.setPadding(4f);
                        if (alt) c.setBackgroundColor(new Color(248, 249, 252));
                        tbl.addCell(c);
                    }
                    alt = !alt;
                }
                if (s.rows.isEmpty()) {
                    PdfPCell empty = new PdfPCell(new Phrase("— no rows —", cellFont));
                    empty.setColspan(s.cols.size());
                    empty.setHorizontalAlignment(Element.ALIGN_CENTER);
                    empty.setPadding(6f);
                    tbl.addCell(empty);
                }
                doc.add(tbl);
            }
            // Footer line (admin-editable).
            if (tpl.getFooterLine() != null && !tpl.getFooterLine().isBlank()) {
                Paragraph f = new Paragraph(tpl.getFooterLine(), footerFont);
                f.setAlignment(Element.ALIGN_CENTER);
                f.setSpacingBefore(14f);
                doc.add(f);
            }
            doc.close();
            return buf.toByteArray();
        } catch (DocumentException ex) {
            throw AppException.internalError("PDF render failed: " + ex.getMessage());
        }
    }

    private byte[] toXlsx(String title, List<Section> sections) throws IOException {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200);
             ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            CellStyle headerStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font font = wb.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(font);
            headerStyle.setFillForegroundColor(IndexedColors.GREY_50_PERCENT.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            for (int si = 0; si < sections.size(); si++) {
                Section s = sections.get(si);
                String sheetName = (s.heading != null ? s.heading : title);
                sheetName = sheetName.length() > 31 ? sheetName.substring(0, 31) : sheetName;
                Sheet sheet = wb.createSheet(sanitizeSheetName(sheetName, si));
                Row h = sheet.createRow(0);
                for (int i = 0; i < s.cols.size(); i++) {
                    Cell c = h.createCell(i);
                    c.setCellValue(s.cols.get(i));
                    c.setCellStyle(headerStyle);
                }
                for (int ri = 0; ri < s.rows.size(); ri++) {
                    Row r = sheet.createRow(ri + 1);
                    List<String> values = s.rows.get(ri);
                    for (int ci = 0; ci < values.size(); ci++) {
                        r.createCell(ci).setCellValue(values.get(ci) == null ? "" : values.get(ci));
                    }
                }
            }
            wb.write(buf);
            wb.dispose();
            return buf.toByteArray();
        }
    }

    private byte[] toCsv(List<String> cols, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append(cols.stream().map(this::csvQuote)
                .collect(java.util.stream.Collectors.joining(","))).append('\n');
        for (List<String> r : rows) {
            sb.append(r.stream().map(this::csvQuote)
                    .collect(java.util.stream.Collectors.joining(","))).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] toCsvSections(List<Section> sections) {
        StringBuilder sb = new StringBuilder();
        for (Section s : sections) {
            if (s.heading != null) sb.append("# ").append(s.heading).append('\n');
            sb.append(s.cols.stream().map(this::csvQuote)
                    .collect(java.util.stream.Collectors.joining(","))).append('\n');
            for (List<String> r : s.rows) {
                sb.append(r.stream().map(this::csvQuote)
                        .collect(java.util.stream.Collectors.joining(","))).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ─── Helpers ──────────────────────────────────────────────

    private String requireTable(String recordType) {
        String t = TABLES.get(recordType == null ? "" : recordType.toUpperCase());
        if (t == null) throw AppException.badRequest("Unknown recordType: " + recordType);
        return t;
    }

    private static String str(Object o)       { return o == null ? "" : String.valueOf(o); }
    private static String trim(String s, int n) { return s == null || s.length() <= n ? s : s.substring(0, n) + "…"; }
    private static String fmtTs(Object o) {
        if (o == null) return "";
        if (o instanceof java.sql.Timestamp ts) return ts.toLocalDateTime().format(TS_SHORT);
        if (o instanceof java.time.LocalDateTime ld) return ld.format(TS_SHORT);
        return String.valueOf(o);
    }
    private String csvQuote(String v) {
        if (v == null) return "";
        if (v.indexOf(',') < 0 && v.indexOf('"') < 0 && v.indexOf('\n') < 0) return v;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
    private static String sanitizeSheetName(String name, int ix) {
        String s = name.replaceAll("[\\\\/?*\\[\\]]", "_");
        if (s.isBlank()) s = "Sheet" + (ix + 1);
        return s;
    }

    /** Named section inside a multi-table report. */
    private record Section(String heading, List<String> cols, List<List<String>> rows) {}
}
