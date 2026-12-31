package com.qms.module.qms.common.export;

import com.qms.common.exception.AppException;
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
 *   LOG     — the register: one line per record raised in a date range,
 *             with what happened, who handles it and how it ended.
 *             Single changes are in the audit trail.
 *
 *   SUMMARY — aggregation: counts by status, category, priority,
 *             month, and the top-10 slowest-closing records. One-page
 *             dashboard the QA head prints for monthly review.
 *
 * Both formats: PDF / XLSX / CSV. Watermark on PDF via the shared
 * the admin PDF template (PdfTemplateDecorator).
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

    @PersistenceContext
    private EntityManager em;

    // Phase 4 Stage 9G — admin-editable PDF template per module.
    private final com.qms.module.admin.pdftemplate.service.PdfTemplateService pdfTemplateService;


    public enum Format { PDF, XLSX, CSV }
    public enum Report { LOG, SUMMARY }

    // ─── Public entry points ──────────────────────────────────

    /**
     * The register of {@code recordType}: one line per record raised in
     * [from, to]. Null bounds default to last-90-days through now.
     */
    @Transactional(readOnly = true)
    public byte[] exportLog(String recordType, LocalDate from, LocalDate to, Format format) {
        requireTable(recordType);
        LocalDate dFrom = from != null ? from : LocalDate.now().minusDays(90);
        LocalDate dTo   = to   != null ? to   : LocalDate.now();
        // A page has room for the main columns only; a sheet carries all of them.
        List<LogCol> cols = logColumns(recordType.toUpperCase()).stream().filter(c -> format != Format.PDF || c.main()).toList();

        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                "SELECT " + String.join(", ", cols.stream().map(LogCol::sql).toList())
              + "  FROM " + TABLES.get(recordType.toUpperCase()) + " r "
              + " WHERE r.is_deleted = FALSE AND r.created_at >= :from AND r.created_at < :to "
              + " ORDER BY r.created_at, r.id")
                .setParameter("from", dFrom.atStartOfDay())
                .setParameter("to",   dTo.plusDays(1).atStartOfDay())
                .getResultList();

        return writeTable(format, recordType,
                words(recordType) + " log (" + DAY.format(dFrom) + " to " + DAY.format(dTo) + ")",
                cols.stream().map(LogCol::label).toList(),
                rows.stream().map(r -> Arrays.stream(r).map(QmsReportExportService::cell).toList()).toList());
    }

    /** One column of the log; {@code main} columns are the ones a printed page has room for. */
    private record LogCol(String label, String sql, boolean main) {}

    private static LogCol main(String label, String sql) { return new LogCol(label, sql, true); }
    private static LogCol more(String label, String sql) { return new LogCol(label, sql, false); }

    /** The columns of a log: what happened, where, who, and how it ended. Codes and row ids stay out. */
    private static List<LogCol> logColumns(String type) {
        List<LogCol> c = new ArrayList<>(List.of(
                main("Number", "r.record_number"), main("Raised on", "CAST(r.created_at AS DATE)"), main("Title", "r.title"),
                more("Description", "r.description"), main("Department", "r.department"), main("Raised by", person("raised_by"))));
        switch (type) {
            case "CAPA" -> c.addAll(List.of(more("Source", "r.source"), more("Source record", "r.parent_record_number"), more("Type", "r.capa_type"),
                    more("Product", "r.product_name"), more("Batch", "r.batch_number"), more("Root cause", "COALESCE(r.root_cause_narrative, r.root_cause)"),
                    more("Corrective action", "r.corrective_action"), more("Preventive action", "r.preventive_action"),
                    more("Effective", "CASE WHEN r.is_effective THEN 'Yes' WHEN r.is_effective = FALSE THEN 'No' END")));
            case "DEVIATION" -> c.addAll(List.of(more("Type", "r.deviation_type"), more("Observed on", "r.observation_date"),
                    more("Batch", "COALESCE(r.batch_number, r.product_batch)"), more("Process area", "r.process_area"), more("Impact", "r.impact_assessment"),
                    more("Root cause", "r.root_cause"), more("Corrective action", "r.corrective_action"), more("CAPA", "COALESCE(r.linked_capa_number, r.capa_reference)")));
            case "INCIDENT" -> c.addAll(List.of(more("Type", "r.incident_type"), more("Location", "r.location"), more("Happened on", "r.occurrence_date"),
                    more("Immediate action", "r.immediate_action"), more("Investigation", "r.investigation_details"), more("Root cause", "r.root_cause"),
                    more("Corrective action", "r.corrective_action"), more("CAPA", "COALESCE(r.linked_capa_number, r.capa_reference)"),
                    more("Deviation", "r.spawned_deviation_number")));
            case "MARKET_COMPLAINT" -> c.addAll(List.of(main("Customer", "r.customer_name"), more("Country", "r.customer_country"),
                    more("Received on", "r.received_date"), main("Product", "r.product_name"), main("Batch", "r.batch_number"),
                    more("Complaint type", "r.complaint_category"), more("Investigation", "r.investigation_findings"), more("Root cause", "r.root_cause"),
                    more("Corrective action", "r.corrective_action"), more("Reply to customer", "r.customer_response"), more("CAPA", "r.capa_reference")));
            default -> c.addAll(List.of(more("Type", "COALESCE(r.change_category, r.change_type)"), more("Reason", "r.change_reason"),
                    more("Product or material", "r.product_material"), more("Risk assessment", "r.risk_assessment"),
                    more("Implementation plan", "r.implementation_plan"), more("Implemented on", "r.implementation_date"), more("CAPA", "r.linked_capa_number")));
        }
        c.addAll(List.of(main("Category", "r.category"), more("Priority", "r.priority"), main("Status", "r.status"), more("Assigned to", person("assigned_to")),
                main("Target date", "r.target_completion_date"), main("Closed on", "r.closed_date"), more("Approved by", person("approved_by"))));
        return c;
    }

    /** The full name of the person behind {@code <what>_id}, or the name kept on the record. */
    private static String person(String what) {
        return "COALESCE((SELECT NULLIF(TRIM(CONCAT(u.first_name, ' ', u.last_name)), '') FROM users u WHERE u.id = r." + what + "_id), r." + what + "_name)";
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("[A-Z][A-Z0-9]*(_[A-Z0-9]+)+|[A-Z]{5,}");

    /** A value as people read it: dates by day, codes as words, formatted texts without their markup. */
    private static String cell(Object o) {
        if (o == null) return "";
        if (o instanceof java.sql.Date d) return DAY.format(d.toLocalDate());
        if (o instanceof LocalDate d) return DAY.format(d);
        String s = o.toString();
        if (s.indexOf('<') >= 0 || s.indexOf('&') >= 0) s = com.qms.common.util.HtmlSanitizer.toPlainText(s);
        if (CODE.matcher(s).matches()) s = words(s);
        s = s.strip();
        return s.length() > 32_000 ? s.substring(0, 32_000) + "…" : s;   // a sheet cell holds no more
    }

    private static String words(String code) {
        String s = code.replace('_', ' ').toLowerCase();
        s = Character.toUpperCase(s.charAt(0)) + s.substring(1);
        return s.replaceAll("(?i)\\bcapa\\b", "CAPA").replaceAll("\\bqa\\b", "QA").replaceAll("\\bhod\\b", "HOD").replaceAll("\\bra\\b", "RA");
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
            Document doc = new Document(PageSize.A4.rotate(), 36, 36, 64, 44);
            PdfWriter writer = PdfWriter.getInstance(doc, buf);
            // Logo, header, footer, page numbers and watermark come from the admin template.
            writer.setPageEvent(pdfTemplateService.decorator(recordType, title, null));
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
