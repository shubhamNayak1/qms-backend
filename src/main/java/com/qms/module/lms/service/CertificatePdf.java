package com.qms.module.lms.service;

import com.qms.common.util.PdfDoc;
import com.lowagie.text.*;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.*;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingCertificate;
import com.qms.module.lms.entity.TrainingProgram;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/** The certificate a trainee keeps: one page, A4 across. */
final class CertificatePdf {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale.ENGLISH);
    private static final Color INK = new Color(31, 41, 55), MUTED = new Color(100, 110, 125), LINE = new Color(11, 61, 145);

    private CertificatePdf() {}

    static byte[] of(TrainingCertificate c, String company, Image logo, String signedNote) {
        Enrollment e = c.getEnrollment();
        TrainingProgram p = e == null ? null : e.getProgram();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new PdfDoc(PageSize.A4.rotate(), 72, 72, 58, 50);
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            doc.open();
            doc.addTitle("Training certificate " + c.getCertificateNumber());
            frame(writer);
            if (logo != null) {
                logo.scaleToFit(150, 46);
                logo.setAlignment(Element.ALIGN_CENTER);
                doc.add(logo);
            }
            line(doc, company, 13, true, MUTED, 4, 14);
            line(doc, "Certificate of Training", 30, true, LINE, 0, 18);
            line(doc, "This certifies that", 12, false, MUTED, 0, 6);
            line(doc, text(c.getUserName()), 24, true, INK, 0, 6);
            line(doc, "has completed the training", 12, false, MUTED, 0, 6);
            line(doc, text(c.getProgramTitle()), 18, true, INK, 0, 2);
            line(doc, text(c.getProgramCode()), 11, false, MUTED, 0, 12);
            if (p != null && p.getQualificationCriteria() != null && !p.getQualificationCriteria().isBlank())
                line(doc, p.getQualificationCriteria(), 10, false, MUTED, 0, 10);

            PdfPTable facts = new PdfPTable(4);
            facts.setWidthPercentage(100);
            facts.setSpacingBefore(8);
            fact(facts, "Issued on", day(c.getIssuedDate()));
            fact(facts, "Valid until", c.getExpiryDate() == null ? "No expiry" : day(c.getExpiryDate()));
            fact(facts, "Exam result", c.getScoreAchieved() == null ? "No exam" : c.getScoreAchieved() + " %");
            fact(facts, "Trainer", p == null || p.getTrainerName() == null || p.getTrainerName().isBlank()
                    ? p != null && p.getVendorName() != null && !p.getVendorName().isBlank() ? p.getVendorName() : "—" : p.getTrainerName());
            doc.add(facts);

            line(doc, "Issued by " + text(c.getIssuer()), 11, false, INK, 16, 2);
            line(doc, "Certificate no. " + c.getCertificateNumber() + ". " + signedNote, 9, false, MUTED, 0, 0);
            String invalid = switch (c.getStatus()) {
                case REVOKED -> "REVOKED";
                case EXPIRED -> "EXPIRED";
                default -> c.isExpired() ? "EXPIRED" : null;
            };
            if (invalid != null) across(writer, invalid);
            doc.close();
            return out.toByteArray();
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("The certificate could not be made", ex);
        }
    }

    private static void frame(PdfWriter writer) {
        PdfContentByte cb = writer.getDirectContentUnder();
        Rectangle a4 = PageSize.A4.rotate();
        cb.setColorStroke(LINE);
        cb.setLineWidth(2.5f);
        cb.rectangle(24, 24, a4.getWidth() - 48, a4.getHeight() - 48);
        cb.stroke();
        cb.setLineWidth(0.7f);
        cb.rectangle(31, 31, a4.getWidth() - 62, a4.getHeight() - 62);
        cb.stroke();
    }

    private static void across(PdfWriter writer, String word) throws java.io.IOException {
        PdfContentByte cb = writer.getDirectContent();
        cb.saveState();
        PdfGState pale = new PdfGState();
        pale.setFillOpacity(0.22f);
        cb.setGState(pale);
        cb.beginText();
        cb.setFontAndSize(BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED), 110);
        cb.setColorFill(new Color(185, 28, 28));
        cb.showTextAligned(Element.ALIGN_CENTER, word, PageSize.A4.getHeight() / 2, PageSize.A4.getWidth() / 2 - 40, 25);
        cb.endText();
        cb.restoreState();
    }

    private static void line(Document doc, String text, float size, boolean bold, Color color, float before, float after) {
        Paragraph p = new Paragraph(text, FontFactory.getFont(bold ? FontFactory.HELVETICA_BOLD : FontFactory.HELVETICA, size, Font.NORMAL, color));
        p.setAlignment(Element.ALIGN_CENTER);
        p.setSpacingBefore(before);
        p.setSpacingAfter(after);
        doc.add(p);
    }

    private static void fact(PdfPTable t, String label, String value) {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.TOP);
        cell.setBorderColor(new Color(210, 216, 226));
        cell.setPaddingTop(6);
        Paragraph l = new Paragraph(label, FontFactory.getFont(FontFactory.HELVETICA, 9, Font.NORMAL, MUTED));
        Paragraph v = new Paragraph(value, FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, Font.NORMAL, INK));
        l.setAlignment(Element.ALIGN_CENTER);
        v.setAlignment(Element.ALIGN_CENTER);
        cell.addElement(l);
        cell.addElement(v);
        t.addCell(cell);
    }

    private static String day(LocalDate d) { return d == null ? "—" : DAY.format(d); }

    private static String text(String s) { return s == null ? "" : s; }
}
