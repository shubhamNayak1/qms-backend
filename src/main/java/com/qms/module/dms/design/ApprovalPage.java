package com.qms.module.dms.design;

import com.qms.common.util.PdfDoc;
import com.qms.common.util.PdfText;
import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import com.qms.common.util.PdfText.Look;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** The page in front of a document: what it is, and who wrote, reviewed and approved it when. */
final class ApprovalPage {

    /** @param when null while the signature is missing, empty for a line that is signed by hand */
    record Signature(String meaning, String name, String when) {}
    record Content(String company, String kind, String title, List<String[]> facts, String statement, List<Signature> signatures, String note) {}

    private static final Color DARK = new Color(33, 37, 43), GREY = new Color(105, 112, 122), LINE = new Color(205, 210, 217), HEAD = new Color(243, 245, 248);

    private ApprovalPage() {}

    static byte[] draw(Content c, Rectangle size, Color accent, PdfText text) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document pdf = new PdfDoc(size, 54, 54, PageDesign.HEAD + 58, PageDesign.FOOT + 10);
            PdfWriter.getInstance(pdf, out);
            pdf.open();
            pdf.add(paragraph(text, c.company(), Look.of(11, true, GREY), 0));
            pdf.add(paragraph(text, c.kind(), Look.of(11, false, GREY), 20));
            Paragraph title = paragraph(text, c.title(), Look.of(c.title().length() > 90 ? 16 : 21, true, DARK), 3);
            title.setSpacingAfter(20);
            pdf.add(title);

            PdfPTable facts = new PdfPTable(new float[]{1.1f, 3});
            facts.setWidthPercentage(100);
            for (String[] f : c.facts()) {
                facts.addCell(cell(text, f[0], Look.of(9.5f, false, GREY), null));
                facts.addCell(cell(text, f[1], Look.of(9.5f, true, DARK), null));
            }
            pdf.add(facts);
            if (c.statement() != null) pdf.add(paragraph(text, c.statement(), Look.of(11, false, DARK), 22));

            Paragraph head = paragraph(text, "Signatures", Look.of(12, true, accent), 24);
            head.setSpacingAfter(7);
            pdf.add(head);
            PdfPTable signed = new PdfPTable(new float[]{1.5f, 2, 1.7f});
            signed.setWidthPercentage(100);
            signed.setHeaderRows(1);
            for (String h : List.of("Meaning", "Name", "Date and time")) signed.addCell(cell(text, h, Look.of(9, true, DARK), HEAD));
            for (Signature s : c.signatures()) {
                signed.addCell(cell(text, s.meaning(), Look.of(9.5f, false, DARK), null));
                signed.addCell(cell(text, s.name(), Look.of(9.5f, true, DARK), null));
                signed.addCell(cell(text, s.when() == null ? "Not signed yet" : s.when(), Look.of(9.5f, false, s.when() == null ? new Color(176, 32, 32) : DARK), null));
            }
            boolean byHand = c.signatures().stream().anyMatch(s -> "".equals(s.when()));
            for (int i = 0; i < signed.getRows().size(); i++) {
                PdfPRow row = (PdfPRow) signed.getRows().get(i);
                for (PdfPCell cell : row.getCells()) if (cell != null) cell.setMinimumHeight(byHand && i > 0 ? 36 : 0);
            }
            pdf.add(signed);
            if (c.note() != null) pdf.add(paragraph(text, c.note(), Look.of(8, false, GREY), 9));
            pdf.close();
            return out.toByteArray();
        }
    }

    private static Paragraph paragraph(PdfText text, String s, Look look, float before) {
        Paragraph p = new Paragraph(look.size() * 1.3f);
        p.addAll(text.chunks(s, look));
        p.setSpacingBefore(before);
        return p;
    }

    private static PdfPCell cell(PdfText text, String s, Look look, Color background) {
        PdfPCell c = new PdfPCell(text.phrase(s, look));
        c.setPadding(6);
        c.setPaddingTop(4);
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColor(LINE);
        c.setBorderWidth(0.6f);
        if (background != null) c.setBackgroundColor(background);
        return c;
    }
}
