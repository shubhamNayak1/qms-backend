package com.qms.module.qms.common.export;

import com.qms.common.util.PdfDoc;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Phase 4 Stage 6E — Generic grid export for every QMS record type.
 *
 * One service, three formats (PDF / XLSX / CSV). Each QMS table has
 * the same core columns thanks to the shared QmsRecord mapped
 * superclass, so a single native SQL query serves every module.
 *
 * Watermark on PDF: username + timestamp (Phase 4 Stage 5A pattern
 * via the admin PDF template (PdfTemplateDecorator)) applied when the writer is wrapped.
 *
 * Authorisation — needs the record type's Export permission.
 * {@code scope=mine} = assigned_to_id = caller; {@code scope=all} = every record.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QmsGridExportService {

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint");

    private static final List<String> COLUMNS = List.of(
            "Record #", "Title", "Category", "Status", "Priority",
            "Raised By", "Assignee", "Created", "Target", "Closed");

    private static final String SELECT =
            "SELECT record_number, title, category, status, priority,"
          + "       raised_by_name, assigned_to_name, created_at,"
          + "       target_completion_date, closed_date";

    private static final DateTimeFormatter TS_SHORT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy");

    @PersistenceContext
    private EntityManager em;

    private final OrgSecurityService orgSecurity;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final com.qms.module.admin.pdftemplate.service.PdfTemplateService pdfTemplateService;


    public enum Format { PDF, XLSX, CSV }

    /** Public entry point. */
    @Transactional(readOnly = true)
    public byte[] export(String recordType, String scope, Format format, String status, String search) {
        String table = TABLES.get(recordType == null ? "" : recordType.toUpperCase());
        if (table == null) throw AppException.badRequest("Unknown recordType: " + recordType);

        access.requireExport(recordType);
        List<Object[]> rows = fetch(table, resolveMineOnly(scope), status, search);
        List<List<String>> stringRows = rows.stream().map(QmsGridExportService::row).toList();

        try {
            return switch (format) {
                case PDF  -> toPdf(recordType, stringRows);
                case XLSX -> toXlsx(recordType, stringRows);
                case CSV  -> toCsv(stringRows);
            };
        } catch (IOException ioe) {
            throw AppException.internalError("Export failed: " + ioe.getMessage());
        }
    }

    public String filename(String recordType, Format format) {
        String ext = switch (format) {
            case PDF -> "pdf";
            case XLSX -> "xlsx";
            case CSV -> "csv";
        };
        return recordType.toLowerCase() + "-grid." + ext;
    }

    // ── format writers ──

    private byte[] toPdf(String recordType, List<List<String>> rows) {
        try (ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            Document doc = new PdfDoc(PageSize.A4.rotate(), 36, 36, 64, 44);
            PdfWriter writer = PdfWriter.getInstance(doc, buf);
            writer.setPageEvent(pdfTemplateService.decorator(recordType, recordType + " · grid export", null));
            doc.open();
            Font titleFont  = new Font(Font.HELVETICA, 14, Font.BOLD, new Color(33, 33, 33));
            Font headerFont = new Font(Font.HELVETICA, 9,  Font.BOLD, Color.WHITE);
            Font cellFont   = new Font(Font.HELVETICA, 9,  Font.NORMAL, new Color(33, 33, 33));

            Paragraph title = new Paragraph(recordType + " · grid export", titleFont);
            title.setSpacingAfter(10f);
            doc.add(title);

            PdfPTable table = new PdfPTable(COLUMNS.size());
            table.setWidthPercentage(100f);
            table.setHeaderRows(1);
            for (String c : COLUMNS) {
                PdfPCell h = new PdfPCell(new Phrase(c, headerFont));
                h.setBackgroundColor(new Color(63, 81, 181));
                h.setHorizontalAlignment(Element.ALIGN_LEFT);
                h.setPadding(5f);
                table.addCell(h);
            }
            boolean alt = false;
            for (List<String> r : rows) {
                for (String v : r) {
                    PdfPCell c = new PdfPCell(new Phrase(v == null ? "" : v, cellFont));
                    c.setPadding(4f);
                    if (alt) c.setBackgroundColor(new Color(248, 249, 252));
                    table.addCell(c);
                }
                alt = !alt;
            }
            doc.add(table);
            doc.close();
            return buf.toByteArray();
        } catch (IOException | DocumentException ex) {
            throw AppException.internalError("PDF render failed: " + ex.getMessage());
        }
    }

    private byte[] toXlsx(String recordType, List<List<String>> rows) throws IOException {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200);
             ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            Sheet s = wb.createSheet(recordType);
            CellStyle headerStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font font = wb.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(font);
            headerStyle.setFillForegroundColor(IndexedColors.GREY_50_PERCENT.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Row h = s.createRow(0);
            for (int i = 0; i < COLUMNS.size(); i++) {
                Cell c = h.createCell(i);
                c.setCellValue(COLUMNS.get(i));
                c.setCellStyle(headerStyle);
            }
            int rIdx = 1;
            for (List<String> row : rows) {
                Row r = s.createRow(rIdx++);
                for (int i = 0; i < row.size(); i++) {
                    r.createCell(i).setCellValue(row.get(i) == null ? "" : row.get(i));
                }
            }
            wb.write(buf);
            return buf.toByteArray();
        }
    }

    private byte[] toCsv(List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < COLUMNS.size(); i++) {
            sb.append(csv(COLUMNS.get(i))).append(i == COLUMNS.size() - 1 ? '\n' : ',');
        }
        for (List<String> r : rows) {
            for (int i = 0; i < r.size(); i++) {
                sb.append(csv(r.get(i))).append(i == r.size() - 1 ? '\n' : ',');
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ── row-level helpers ──

    @SuppressWarnings("unchecked")
    private List<Object[]> fetch(String table, boolean mineOnly, String status, String search) {
        boolean byStatus = status != null && !status.isBlank(), bySearch = search != null && !search.isBlank();
        String q = SELECT + " FROM " + table
                 + " WHERE is_deleted = FALSE"
                 + (mineOnly ? " AND assigned_to_id = :uid" : "")
                 + (byStatus ? " AND status = :status" : "")
                 + (bySearch ? " AND (LOWER(title) LIKE :search OR LOWER(record_number) LIKE :search)" : "")
                 + " ORDER BY created_at DESC"
                 + " LIMIT 2000";
        var query = em.createNativeQuery(q);
        if (mineOnly) {
            Long me = orgSecurity.currentUser().map(User::getId)
                    .orElseThrow(() -> AppException.forbidden("Not authenticated."));
            query.setParameter("uid", me);
        }
        if (byStatus) query.setParameter("status", status);
        if (bySearch) query.setParameter("search", "%" + search.trim().toLowerCase() + "%");
        return query.getResultList();
    }

    private static List<String> row(Object[] r) {
        return List.of(
                s(r[0]), s(r[1]), s(r[2]), s(r[3]), s(r[4]),
                s(r[5]), s(r[6]), ts(r[7]), ts(r[8]), ts(r[9]));
    }

    private static String s(Object v) { return v == null ? "" : v.toString(); }
    private static String ts(Object v) {
        if (v == null) return "";
        try {
            // Accept either java.sql.Date / Timestamp or LocalDate / LocalDateTime
            if (v instanceof java.sql.Timestamp t)   return TS_SHORT.format(t.toLocalDateTime().toLocalDate());
            if (v instanceof java.sql.Date d)         return TS_SHORT.format(d.toLocalDate());
            if (v instanceof java.time.LocalDateTime d) return TS_SHORT.format(d.toLocalDate());
            if (v instanceof java.time.LocalDate d)     return TS_SHORT.format(d);
            return v.toString();
        } catch (Exception e) { return v.toString(); }
    }

    private static String csv(String v) {
        if (v == null) return "";
        boolean q = v.contains(",") || v.contains("\"") || v.contains("\n");
        String out = v.replace("\"", "\"\"");
        return q ? "\"" + out + "\"" : out;
    }

    private boolean resolveMineOnly(String scope) {
        if (scope == null || "mine".equalsIgnoreCase(scope)) return true;
        if ("all".equalsIgnoreCase(scope)) {
            return false; // the Export permission covers every department
        }
        throw AppException.badRequest("Unknown scope: " + scope + " (mine|all)");
    }
}
