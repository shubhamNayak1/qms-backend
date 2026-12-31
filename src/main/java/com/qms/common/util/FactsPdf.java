package com.qms.common.util;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** A simple printout: the facts of one thing, then its tables. */
public final class FactsPdf {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale.ENGLISH),
            TIME = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", java.util.Locale.ENGLISH);
    private static final Color INK = new Color(31, 41, 55), MUTED = new Color(100, 110, 125), HEAD = new Color(238, 241, 246), LINE = new Color(210, 216, 226);

    private FactsPdf() {}

    public static byte[] of(String company, Image logo, String kind, String number, String name, List<String[]> facts, Map<String, List<Map<String, Object>>> parts, String printedBy) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new PdfDoc(PageSize.A4, 42, 42, 48, 48);
        String foot = number + "  |  Printed by " + printedBy + " on " + TIME.format(ZoneIds.nowApp()) + "  |  Page ";
        PdfWriter.getInstance(doc, out).setPageEvent(new PdfPageEventHelper() {
            @Override
            public void onEndPage(PdfWriter writer, Document d) {
                PdfContentByte cb = writer.getDirectContent();
                cb.setColorStroke(LINE);
                cb.moveTo(d.left(), d.bottom() - 4);
                cb.lineTo(d.right(), d.bottom() - 4);
                cb.stroke();
                cb.beginText();
                PdfText.show(cb, font(8, false, MUTED).getCalculatedBaseFont(false), 8, MUTED, Element.ALIGN_LEFT, foot + writer.getPageNumber(), d.left(), d.bottom() - 16, 0);
                cb.endText();
            }
        });
        doc.open();
        doc.addTitle(kind + " " + number);
        if (logo != null) { logo.scaleToFit(130, 40); doc.add(logo); }
        if (company != null && !company.isEmpty()) doc.add(new Paragraph(company, font(10, true, MUTED)));
        doc.add(new Paragraph(kind, font(17, true, INK)));
        Paragraph sub = new Paragraph(number.equals(name) ? number : number + "  " + name, font(11, false, INK));
        sub.setSpacingAfter(10);
        doc.add(sub);
        PdfPTable t = new PdfPTable(new float[]{28, 72});
        t.setWidthPercentage(100);
        for (String[] f : facts) { t.addCell(cell(f[0], true, HEAD)); t.addCell(cell(f[1], false, null)); }
        doc.add(t);
        parts.forEach((title, rows) -> {
            Paragraph h = new Paragraph(title + " (" + rows.size() + ")", font(12, true, INK));
            h.setSpacingBefore(14);
            h.setSpacingAfter(5);
            doc.add(h);
            if (rows.isEmpty()) { doc.add(new Paragraph("None", font(9, false, MUTED))); return; }
            PdfPTable p = new PdfPTable(rows.get(0).size());
            p.setWidthPercentage(100);
            p.setHeaderRows(1);
            rows.get(0).keySet().forEach(k -> p.addCell(cell(k, true, HEAD)));
            rows.forEach(r -> r.forEach((k, v) -> p.addCell(cell(text(k, v), false, null))));
            doc.add(p);
        });
        doc.close();
        return out.toByteArray();
    }

    /** Columns that hold codes; everything else was typed by a person and is printed as typed. */
    private static final java.util.Set<String> CODES = java.util.Set.of("Status", "Level", "Source", "Rule", "Outcome", "Category", "Criticality", "Scope", "Kind",
            "Result", "Severity", "Signal", "Decision", "To", "Activity");

    /** Dates in words, codes such as PENDING_HEAD_QA as plain text. */
    public static String text(String label, Object v) {
        String s = text(v);
        return CODES.contains(label) && s.matches("[A-Z]+(_[A-Z0-9]+)+|[A-Z]{3,}") ? s.charAt(0) + s.substring(1).toLowerCase().replace('_', ' ') : s;
    }

    public static String text(Object v) {
        if (v == null) return "";
        if (v instanceof java.sql.Timestamp t) return TIME.format(t.toLocalDateTime());
        if (v instanceof LocalDateTime t) return TIME.format(t);
        if (v instanceof java.sql.Date d) return DAY.format(d.toLocalDate());
        if (v instanceof LocalDate d) return DAY.format(d);
        if (v instanceof java.math.BigDecimal n) return n.stripTrailingZeros().toPlainString();
        return v.toString();
    }

    private static PdfPCell cell(String s, boolean bold, Color fill) {
        PdfPCell c = new PdfPCell(new Phrase(s, font(9, bold, INK)));
        c.setPadding(5);
        c.setBorderColor(LINE);
        if (fill != null) c.setBackgroundColor(fill);
        return c;
    }

    private static Font font(float size, boolean bold, Color color) {
        return FontFactory.getFont(bold ? FontFactory.HELVETICA_BOLD : FontFactory.HELVETICA, size, Font.NORMAL, color);
    }
}
