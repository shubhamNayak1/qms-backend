package com.qms.module.dms.service;

import com.lowagie.text.Element;
import com.lowagie.text.Image;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.*;
import com.qms.common.exception.AppException;
import com.qms.module.dms.copy.DmsSettings;
import com.qms.module.dms.copy.QrCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** Writes a mark on every page of a PDF: a large diagonal text, up to two footer lines and a QR code. */
@Slf4j
@Service
public class DmsCopyWatermarkService {

    /** @param link where the QR code leads, or null for no code */
    public record Mark(String banner, Color colour, List<String> footer, String link) {}

    private static final float QR = 46;

    public byte[] stamp(byte[] pdf, Mark mark, DmsSettings.Style style) { return stamp(pdf, mark, style, 0); }

    /** @param withLogo so many pages at the front already show the logo of the PDF template */
    public byte[] stamp(byte[] pdf, Mark mark, DmsSettings.Style style, int withLogo) {
        boolean top = style.position() == DmsSettings.StampPosition.TOP;
        float largest = switch (style.size()) { case SMALL -> top ? 12 : 26; case MEDIUM -> top ? 17 : 36; case LARGE -> top ? 24 : 46; };
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfReader  reader  = new PdfReader(pdf);
            PdfStamper stamper = new PdfStamper(reader, out);
            BaseFont   font    = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
            boolean[][] code   = mark.link() == null ? null : QrCode.of(mark.link());

            Image logo = logo(style);

            for (int p = 1; p <= reader.getNumberOfPages(); p++) {
                PdfContentByte over = stamper.getOverContent(p);
                // Rotated pages are drawn upright, so measure them that way.
                Rectangle page = reader.getPageSizeWithRotation(p);
                over.saveState();

                over.setGState(opacity(style.strength() / 100f));
                over.beginText();
                double diagonal = Math.min(page.getWidth(), page.getHeight()) * Math.sqrt(2) - 60;
                over.setFontAndSize(font, sizeToFit(font, mark.banner(), largest, top ? page.getWidth() - 200 : (float) diagonal));
                over.setColorFill(mark.colour());
                over.showTextAligned(Element.ALIGN_CENTER, mark.banner(), (page.getLeft() + page.getRight()) / 2f,
                        top ? page.getTop() - 10 - largest * 0.75f : (page.getTop() + page.getBottom()) / 2f, top ? 0 : 45);
                over.endText();
                if (logo != null && p > withLogo) {
                    over.setGState(opacity(1f));
                    logo.setAbsolutePosition(page.getLeft() + 24, page.getTop() - 8 - logo.getScaledHeight());
                    over.addImage(logo);
                }

                over.setGState(opacity(1f));
                over.beginText();
                over.setColorFill(Color.DARK_GRAY);
                float room = page.getWidth() - 48 - (code == null ? 0 : QR + 6);
                for (int i = 0; i < mark.footer().size(); i++) {
                    String line = mark.footer().get(i);
                    over.setFontAndSize(font, sizeToFit(font, line, 7.5f, room));
                    over.showTextAligned(Element.ALIGN_LEFT, line, page.getLeft() + 24,
                            page.getBottom() + 12 + 10 * (mark.footer().size() - 1 - i), 0);
                }
                over.endText();
                if (code != null) draw(over, code, page.getRight() - QR - 10, page.getBottom() + 10, QR);

                over.restoreState();
            }
            stamper.close();
            reader.close();
            return out.toByteArray();
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("PDF stamp failed: {}", ex.getMessage());
            throw AppException.badRequest("This PDF can't be marked, probably because it is protected or damaged. "
                    + "Its owner can upload an unprotected file as a new version.");
        }
    }

    private static Image logo(DmsSettings.Style style) {
        if (style.logo() == null) return null;
        try {
            Image logo = Image.getInstance(style.logoBytes());
            logo.scaleToFit(72, 26);
            return logo;
        } catch (Exception ex) {
            throw AppException.badRequest("The logo can't be read. Use a PNG or JPG picture.");
        }
    }

    byte[] samplePage() {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            com.lowagie.text.Document pdf = new com.lowagie.text.Document(com.lowagie.text.PageSize.A4, 60, 60, 80, 80);
            PdfWriter.getInstance(pdf, out);
            pdf.open();
            for (int i = 1; i <= 9; i++) pdf.add(new com.lowagie.text.Paragraph(i + ". This is a sample page. It shows how the stamp looks on a document with text, and whether people can still read what is under it.\n\n"));
            pdf.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw AppException.internalError("The sample could not be made: " + ex.getMessage());
        }
    }

    /** A page to put on a wall: the name of the place and a QR code. */
    public byte[] label(String name, String second, String link) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            com.lowagie.text.Document pdf = new com.lowagie.text.Document(com.lowagie.text.PageSize.A5);
            PdfWriter writer = PdfWriter.getInstance(pdf, out);
            pdf.open();
            BaseFont font = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
            PdfContentByte over = writer.getDirectContent();
            Rectangle page = pdf.getPageSize();
            float middle = page.getWidth() / 2, side = 230;
            draw(over, QrCode.of(link), middle - side / 2, page.getHeight() - 90 - side, side);
            over.setColorFill(Color.BLACK);
            over.beginText();
            over.setFontAndSize(font, 15);
            over.showTextAligned(Element.ALIGN_CENTER, "Scan for the current documents", middle, page.getHeight() - 60, 0);
            over.setFontAndSize(font, sizeToFit(font, name, 30, page.getWidth() - 60));
            over.showTextAligned(Element.ALIGN_CENTER, name, middle, 190, 0);
            if (second != null) {
                over.setFontAndSize(font, 14);
                over.showTextAligned(Element.ALIGN_CENTER, second, middle, 160, 0);
            }
            over.endText();
            pdf.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw AppException.internalError("The label could not be made: " + ex.getMessage());
        }
    }

    /** Several PDFs, one after the other, in one file. */
    public byte[] join(List<byte[]> pdfs) {
        if (pdfs.size() == 1) return pdfs.get(0);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            com.lowagie.text.Document all = new com.lowagie.text.Document();
            PdfCopy copy = new PdfCopy(all, out);
            all.open();
            for (byte[] pdf : pdfs) {
                PdfReader reader = new PdfReader(pdf);
                for (int p = 1; p <= reader.getNumberOfPages(); p++) copy.addPage(copy.getImportedPage(reader, p));
                copy.freeReader(reader);
            }
            all.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw AppException.internalError("The copies could not be put in one file: " + ex.getMessage());
        }
    }

    /** On white, with the quiet border scanners need. */
    private static void draw(PdfContentByte over, boolean[][] code, float x, float y, float side) {
        float square = side / (code.length + 6);
        over.setColorFill(Color.WHITE);
        over.rectangle(x, y, side, side);
        over.fill();
        over.setColorFill(Color.BLACK);
        for (int row = 0; row < code.length; row++) {
            for (int col = 0; col < code.length; col++) {
                int from = col;
                while (col < code.length && code[row][col]) col++;
                if (col > from) over.rectangle(x + (from + 3) * square, y + side - (row + 4) * square, (col - from) * square, square);
            }
        }
        over.fill();
    }

    private static PdfGState opacity(float value) {
        PdfGState gs = new PdfGState();
        gs.setFillOpacity(value);
        return gs;
    }

    /** The largest size up to {@code max} at which the text is no longer than {@code room}. */
    private static float sizeToFit(BaseFont font, String text, float max, float room) {
        return Math.min(max, room / Math.max(font.getWidthPoint(text, 1), 0.01f));
    }
}
