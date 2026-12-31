package com.qms.module.reports.mgmtreview.service;

import com.qms.common.util.PdfDoc;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 10B — PDF renderer for the Management Review KPI pack.
 *
 * Zero dependencies on the rest of the export stack so the scheduler can
 * render without pulling the full QmsReportExportService graph. Takes the
 * already-aggregated model and lays it out as a cover + four sections.
 */
public final class ManagementReviewPdf {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private static final Font FONT_TITLE   = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, Color.BLACK);
    private static final Font FONT_H1      = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, Color.BLACK);
    private static final Font FONT_H2      = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, Color.BLACK);
    private static final Font FONT_BODY    = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);
    private static final Font FONT_MUTE    = FontFactory.getFont(FontFactory.HELVETICA, 9, new Color(100, 100, 100));
    private static final Color SECTION_BG  = new Color(238, 238, 238);

    private ManagementReviewPdf() { /* static */ }

    public static byte[] render(String title, LocalDate from, LocalDate to, Map<String, Object> kpis,
                                com.lowagie.text.pdf.PdfPageEvent pageEvent) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new PdfDoc(PageSize.A4, 48, 48, 64, 48);
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            if (pageEvent != null) writer.setPageEvent(pageEvent);
            doc.open();

            // Cover block
            Paragraph t = new Paragraph(title, FONT_TITLE);
            t.setSpacingAfter(10f);
            doc.add(t);
            Paragraph window = new Paragraph("Review window: " + DATE.format(from) + " — " + DATE.format(to), FONT_MUTE);
            window.setSpacingAfter(16f);
            doc.add(window);

            // Section A: headline KPIs
            addSection(doc, "A. Headline KPIs");
            PdfPTable kpiTable = new PdfPTable(new float[]{3f, 2f});
            kpiTable.setWidthPercentage(100f);
            kpiTable.setSpacingAfter(12f);
            addKpi(kpiTable, "Records raised", str(kpis.get("totalRaised")));
            addKpi(kpiTable, "Records closed", str(kpis.get("totalClosed")));
            addKpi(kpiTable, "Still open at period end", str(kpis.get("stillOpen")));
            addKpi(kpiTable, "Average days to close", str(kpis.get("avgDaysToClose")));
            addKpi(kpiTable, "Open high-risk items (CRITICAL/HIGH)", str(kpis.get("openHighRisk")));
            doc.add(kpiTable);

            // Section B: per-module counts
            addSection(doc, "B. Per-module counts (raised | closed)");
            @SuppressWarnings("unchecked")
            List<Object[]> perModule = (List<Object[]>) kpis.getOrDefault("perModule", List.of());
            PdfPTable mod = new PdfPTable(new float[]{3f, 1.5f, 1.5f});
            mod.setWidthPercentage(100f);
            mod.setSpacingAfter(12f);
            headerRow(mod, "Module", "Raised", "Closed");
            for (Object[] row : perModule) {
                bodyRow(mod, str(row[0]), str(row[1]), str(row[2]));
            }
            if (perModule.isEmpty()) emptyRow(mod, 3, "No records in this window.");
            doc.add(mod);

            // Section C: QRM risk posture
            addSection(doc, "C. Risk posture (register snapshot)");
            PdfPTable risk = new PdfPTable(new float[]{2f, 1f, 1.5f});
            risk.setWidthPercentage(100f);
            risk.setSpacingAfter(12f);
            headerRow(risk, "Risk level", "Count", "Avg RPN");
            @SuppressWarnings("unchecked")
            List<Object[]> riskPosture = (List<Object[]>) kpis.getOrDefault("riskPosture", List.of());
            for (Object[] row : riskPosture) {
                bodyRow(risk, str(row[0]), str(row[1]), str(row[2]));
            }
            if (riskPosture.isEmpty()) emptyRow(risk, 3, "No active risks.");
            doc.add(risk);

            // Section D: oldest-open items
            addSection(doc, "D. Oldest open items (top 10)");
            PdfPTable oldest = new PdfPTable(new float[]{1.2f, 1.5f, 3f, 1.2f, 1f});
            oldest.setWidthPercentage(100f);
            headerRow(oldest, "Module", "Number", "Title", "Status", "Days open");
            @SuppressWarnings("unchecked")
            List<Object[]> oldestOpen = (List<Object[]>) kpis.getOrDefault("oldestOpen", List.of());
            for (Object[] row : oldestOpen) {
                bodyRow(oldest, str(row[0]), str(row[1]), str(row[2]), str(row[3]), str(row[4]));
            }
            if (oldestOpen.isEmpty()) emptyRow(oldest, 5, "No open items.");
            doc.add(oldest);

            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Management Review PDF render failed: " + e.getMessage(), e);
        }
    }

    // ── layout helpers ─────────────────────

    private static void addSection(Document doc, String label) {
        Paragraph p = new Paragraph(label, FONT_H1);
        p.setSpacingBefore(6f);
        p.setSpacingAfter(6f);
        try { doc.add(p); } catch (Exception ignored) {}
    }

    private static void addKpi(PdfPTable t, String label, String value) {
        PdfPCell l = new PdfPCell(new Phrase(label, FONT_BODY));
        l.setBorder(com.lowagie.text.Rectangle.BOX);
        l.setBorderColor(new Color(220, 220, 220));
        l.setPadding(6f);
        PdfPCell v = new PdfPCell(new Phrase(value, FONT_H2));
        v.setBorder(com.lowagie.text.Rectangle.BOX);
        v.setBorderColor(new Color(220, 220, 220));
        v.setPadding(6f);
        v.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(l); t.addCell(v);
    }

    private static void headerRow(PdfPTable t, String... cells) {
        for (String c : cells) {
            PdfPCell cell = new PdfPCell(new Phrase(c, FONT_H2));
            cell.setBackgroundColor(SECTION_BG);
            cell.setPadding(5f);
            t.addCell(cell);
        }
    }

    private static void bodyRow(PdfPTable t, String... cells) {
        for (String c : cells) {
            PdfPCell cell = new PdfPCell(new Phrase(c, FONT_BODY));
            cell.setPadding(4f);
            t.addCell(cell);
        }
    }

    private static void emptyRow(PdfPTable t, int span, String msg) {
        PdfPCell cell = new PdfPCell(new Phrase(msg, FONT_MUTE));
        cell.setColspan(span);
        cell.setPadding(6f);
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        t.addCell(cell);
    }

    private static String str(Object v) {
        if (v == null) return "—";
        if (v instanceof Number n && n.doubleValue() == n.longValue()) {
            return String.valueOf(n.longValue());
        }
        if (v instanceof Number n) {
            return String.format("%.2f", n.doubleValue());
        }
        return String.valueOf(v);
    }
}
