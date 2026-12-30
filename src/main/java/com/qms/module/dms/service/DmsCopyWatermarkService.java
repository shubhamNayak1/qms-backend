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
import java.nio.charset.Charset;
import java.util.List;
import java.util.Map;

/** Writes on every page of a PDF: the stamp (a text with an optional picture), the company logo, a watermark, up to two footer lines and a QR code. */
@Slf4j
@Service
public class DmsCopyWatermarkService {

    /**
     * @param link   where the QR code leads, or null for no code
     * @param tokens for the watermark: user, time, date, record, version and title
     */
    public record Mark(String banner, Color colour, List<String> footer, String link, Map<String, String> tokens) {}

    private static final float QR = 46;

    public byte[] stamp(byte[] pdf, Mark mark, DmsSettings.Style style) { return stamp(pdf, mark, style, 0); }

    /** @param withLogo so many pages at the front already have a header with the company logo */
    public byte[] stamp(byte[] pdf, Mark mark, DmsSettings.Style style, int withLogo) {
        boolean top = style.position() == DmsSettings.StampPosition.TOP;
        float largest = switch (style.size()) { case SMALL -> top ? 12 : 26; case MEDIUM -> top ? 17 : 36; case LARGE -> top ? 24 : 46; };
        int angle = style.position() == DmsSettings.StampPosition.DIAGONAL ? 45 : 0;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfReader  reader  = new PdfReader(pdf);
            PdfStamper stamper = new PdfStamper(reader, out);
            BaseFont   font    = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
            boolean[][] code   = mark.link() == null ? null : QrCode.of(mark.link());

            Image picture = picture(style), logo = logo(style);

            for (int p = 1; p <= reader.getNumberOfPages(); p++) {
                PdfContentByte over = stamper.getOverContent(p);
                // Rotated pages are drawn upright, so measure them that way.
                Rectangle page = reader.getPageSizeWithRotation(p);
                over.saveState();

                float middleX = (page.getLeft() + page.getRight()) / 2f, middleY = (page.getTop() + page.getBottom()) / 2f;
                // The stamp is in the middle, so the watermark goes below it.
                watermark(over, font, style.watermark(), mark.tokens(), page, middleX, top ? middleY : page.getBottom() + page.getHeight() * 0.27f);

                boolean logoHere = logo != null && p > withLogo;
                boolean logoInMiddle = logoHere && style.logoPosition() == DmsSettings.LogoPosition.CENTER;
                over.setGState(opacity(style.strength() / 100f));
                float pictureRoom = picture == null || !top ? 0 : picture.getScaledWidth() + 8;
                float room = angle == 45 ? (float) (Math.min(page.getWidth(), page.getHeight()) * Math.sqrt(2) - 60)
                        : !top ? page.getWidth() - 80
                        : page.getWidth() - pictureRoom - Math.max(200, logoHere && !logoInMiddle ? 2 * logo.getScaledWidth() + 64 : 0);
                float size = sizeToFit(font, mark.banner(), largest, room);
                float textX = middleX, textY = top ? page.getTop() - 10 - largest * 0.75f - (logoInMiddle ? logo.getScaledHeight() + 2 : 0) : middleY;
                if (picture != null && top) {   // picture and text next to each other, in the middle together
                    textX += pictureRoom / 2;
                    place(over, picture, textX - font.getWidthPoint(mark.banner(), size) / 2 - pictureRoom / 2 - 4, textY + size * 0.36f);
                } else if (picture != null) {   // above the text, turned like it
                    double up = size * 0.75 + 8 + picture.getPlainHeight() / 2, turn = Math.toRadians(angle);
                    place(over, picture, middleX - (float) (up * Math.sin(turn)), middleY + (float) (up * Math.cos(turn)));
                }
                over.beginText();
                over.setFontAndSize(font, size);
                over.setColorFill(mark.colour());
                over.showTextAligned(Element.ALIGN_CENTER, mark.banner(), textX, textY, angle);
                over.endText();
                if (logoHere) {
                    over.setGState(opacity(1f));
                    logo.setAbsolutePosition(switch (style.logoPosition()) {
                        case CENTER -> middleX - logo.getScaledWidth() / 2;
                        case RIGHT -> page.getRight() - 24 - logo.getScaledWidth();
                        default -> page.getLeft() + 24;
                    }, page.getTop() - 8 - logo.getScaledHeight());
                    over.addImage(logo);
                }

                over.setGState(opacity(1f));
                over.beginText();
                over.setColorFill(Color.DARK_GRAY);
                float line = page.getWidth() - 48 - (code == null ? 0 : QR + 6);
                for (int i = 0; i < mark.footer().size(); i++) {
                    String text = mark.footer().get(i);
                    over.setFontAndSize(font, sizeToFit(font, text, 7.5f, line));
                    over.showTextAligned(Element.ALIGN_LEFT, text, page.getLeft() + 24,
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
        } catch (Exception | LinkageError ex) {
            log.warn("PDF stamp failed: {}", ex.toString());
            throw AppException.badRequest("This PDF can't be marked, probably because it is protected or damaged. "
                    + "Its owner can upload an unprotected file as a new version.");
        }
    }

    private static void watermark(PdfContentByte over, BaseFont font, DmsSettings.Watermark w, Map<String, String> tokens, Rectangle page, float x, float y)
            throws com.lowagie.text.DocumentException {
        if (w.type() == DmsSettings.WatermarkType.NONE) return;
        over.setGState(opacity(w.strength() / 100f));
        // As long as fits between the middle of the watermark and the lines at the bottom.
        float room = w.angle() == 0 ? page.getWidth() * 0.75f
                : Math.min((float) ((y - page.getBottom() - 60) * 2 * Math.sqrt(2)), Math.min(page.getWidth(), page.getHeight()) * 1.1f);
        if (w.type() == DmsSettings.WatermarkType.LOGO) {
            Image logo = read(w.logoBytes(), Math.min(room, page.getWidth() * 0.45f), 150, "company logo");
            if (logo == null) return;
            logo.setRotationDegrees(w.angle());
            place(over, logo, x, y);
            return;
        }
        List<String> lines = w.type() == DmsSettings.WatermarkType.TEXT ? List.of(fill(w.text(), tokens)) : List.of(tokens.get("user"), tokens.get("time"));
        double turn = Math.toRadians(w.angle());
        over.beginText();
        over.setColorFill(new Color(110, 110, 110));
        for (int i = 0; i < lines.size(); i++) {
            float down = i * 24;
            over.setFontAndSize(font, sizeToFit(font, lines.get(i), lines.size() == 1 ? 44 : i == 0 ? 34 : 17, room));
            over.showTextAligned(Element.ALIGN_CENTER, lines.get(i), x + (float) (down * Math.sin(turn)), y - (float) (down * Math.cos(turn)), w.angle());
        }
        over.endText();
    }

    private static String fill(String text, Map<String, String> tokens) {
        if (text == null || text.isBlank()) return " ";
        if (!Charset.forName("windows-1252").newEncoder().canEncode(text)) throw AppException.badRequest("The watermark text has signs that can't be shown in the PDF. Use Latin letters.");
        for (Map.Entry<String, String> t : tokens.entrySet()) text = text.replace("{" + t.getKey() + "}", t.getValue());
        return text;
    }

    private static void place(PdfContentByte over, Image image, float middleX, float middleY) throws com.lowagie.text.DocumentException {
        image.setAbsolutePosition(middleX - image.getScaledWidth() / 2, middleY - image.getScaledHeight() / 2);
        over.addImage(image);
    }

    /** The stamp picture is as large as the size of the stamp says, and turned with the text. */
    private static Image picture(DmsSettings.Style style) {
        boolean top = style.position() == DmsSettings.StampPosition.TOP;
        float high = switch (style.size()) { case SMALL -> top ? 14 : 45; case MEDIUM -> top ? 20 : 75; case LARGE -> top ? 28 : 110; };
        Image picture = read(style.pictureBytes(), high * 2.5f, high, "stamp picture");
        if (picture != null && style.position() == DmsSettings.StampPosition.DIAGONAL) picture.setRotationDegrees(45);
        return picture;
    }

    private static Image logo(DmsSettings.Style style) { return read(style.logoBytes(), style.logoHeight() * 2.8f, style.logoHeight(), "company logo"); }

    private static Image read(byte[] data, float width, float height, String what) {
        if (data == null) return null;
        try {
            Image image = Image.getInstance(data);
            image.scaleToFit(width, height);
            return image;
        } catch (Exception ex) {
            throw AppException.badRequest("The " + what + " can't be read. Use a PNG or JPG picture.");
        }
    }

    byte[] samplePages() {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            com.lowagie.text.Document pdf = new com.lowagie.text.Document(com.lowagie.text.PageSize.A4, 60, 60, 110, 80);
            PdfWriter.getInstance(pdf, out);
            pdf.open();
            for (String page : List.of("Written document, or an uploaded one with header and footer", "Uploaded document without header and footer")) {
                pdf.newPage();
                pdf.add(new com.lowagie.text.Paragraph(page + "\n\n", com.lowagie.text.FontFactory.getFont(com.lowagie.text.FontFactory.HELVETICA_BOLD, 14)));
                for (int i = 1; i <= 8; i++) pdf.add(new com.lowagie.text.Paragraph(i + ". This is a sample page. It shows how the stamp looks on a document with text, and whether people can still read what is under it.\n\n"));
            }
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

    /** Whether pages of this PDF can be changed: it opens without a password and its owner did not lock it. */
    public boolean canStamp(byte[] pdf) {
        try (PdfReader reader = new PdfReader(pdf)) {
            return reader.isOpenedWithFullPermissions() && reader.getNumberOfPages() > 0;
        } catch (Exception | LinkageError ex) {   // reading a locked one needs a library that is not here
            return false;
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
