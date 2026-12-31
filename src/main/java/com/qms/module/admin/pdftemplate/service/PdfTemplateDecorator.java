package com.qms.module.admin.pdftemplate.service;

import com.qms.common.util.PdfText;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Image;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfGState;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import lombok.extern.slf4j.Slf4j;

import java.awt.Color;
import java.util.Map;

/**
 * Draws the page furniture of every generated PDF from an admin-designed
 * {@link PdfTemplate}: logo, three header slots, header line, three footer
 * slots, footer line, page number and watermark.
 *
 * Header content sits in the document's top margin and footer content in
 * its bottom margin, so the writer's own body layout is unchanged. A
 * logo shares its side with that side's header text (the text moves next to
 * it). The page total ("of N") is filled in when the document closes.
 */
@Slf4j
public class PdfTemplateDecorator extends PdfPageEventHelper {

    private final PdfTemplate tpl;
    private final Image logo;               // may be null
    private final Map<String, String> tokens;
    private final boolean watermarkAllowed;
    private final String viewer;
    private final String stampTime;

    private BaseFont regular;
    private BaseFont bold;
    private com.lowagie.text.pdf.PdfTemplate total;

    public PdfTemplateDecorator(PdfTemplate tpl, Image logo, Map<String, String> tokens,
                                boolean watermarkAllowed, String viewer, String stampTime) {
        this.tpl = tpl;
        this.logo = logo;
        this.tokens = tokens;
        this.watermarkAllowed = watermarkAllowed;
        this.viewer = viewer == null || viewer.isBlank() ? "SYSTEM" : viewer;
        this.stampTime = stampTime;
    }

    @Override
    public void onOpenDocument(PdfWriter writer, Document doc) {
        try {
            loadFonts();
        } catch (Exception e) {
            log.warn("PDF template fonts failed: {}", e.getMessage());
        }
        total = writer.getDirectContent().createTemplate(40, 12);
    }

    private void loadFonts() throws Exception {
        regular = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        bold = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
    }

    /**
     * Where header and footer go on one page.
     *
     * @param total number of pages, {@link #LATER} to fill it in when the document closes, or 0 for no page number
     */
    public record Page(PdfContentByte canvas, float width, float left, float right, float headTop, float bodyTop,
                       float footBase, float footRight, int number, int total) {}

    private static final int LATER = -1;

    /** Header and footer on a page of a PDF that is already there; no watermark. */
    public void paint(Page page) throws Exception {
        if (regular == null) loadFonts();
        drawHeader(page);
        drawFooter(page);
    }

    @Override
    public void onEndPage(PdfWriter writer, Document doc) {
        if (regular == null) return;
        try {
            drawWatermark(writer, doc);
            float w = doc.getPageSize().getWidth(), right = w - doc.rightMargin();
            Page page = new Page(writer.getDirectContent(), w, doc.leftMargin(), right, doc.getPageSize().getHeight() - 12, doc.top(),
                    Math.max(14, Math.min(22, doc.bottom() - 18)), right, writer.getPageNumber(), LATER);
            drawHeader(page);
            drawFooter(page);
        } catch (Exception e) {
            log.warn("PDF template decoration failed on page {}: {}", writer.getPageNumber(), e.getMessage());
        }
    }

    @Override
    public void onCloseDocument(PdfWriter writer, Document doc) {
        if (total == null || regular == null) return;
        total.beginText();
        total.setFontAndSize(regular, 7.5f);
        total.setColorFill(new Color(90, 90, 90));
        total.setTextMatrix(0, 1.5f);
        total.showText(String.valueOf(writer.getPageNumber() - 1));
        total.endText();
    }

    // ── Header ────────────────────────────────────────────────────────────

    private void drawHeader(Page page) throws Exception {
        PdfContentByte cb = page.canvas();
        float w = page.width(), left = page.left(), right = page.right(), top = page.headTop();
        float band = top + 12 - page.bodyTop();             // space above the body

        String pos = nz(tpl.getLogoPosition(), "NONE");
        boolean hasLogo = logo != null && pos.startsWith("HEADER");
        float logoH = 0, logoW = 0;
        if (hasLogo) {
            logoH = Math.max(10, Math.min(nzInt(tpl.getLogoHeight(), 28), band - 20));
            logoW = logo.getWidth() * (logoH / logo.getHeight());
            float x = switch (pos) {
                case "HEADER_CENTER" -> (w - logoW) / 2f;
                case "HEADER_RIGHT" -> right - logoW;
                default -> left;
            };
            Image img = Image.getInstance(logo);
            img.scaleAbsolute(logoW, logoH);
            img.setAbsolutePosition(x, top - logoH);
            cb.addImage(img);
        }
        float baseline = hasLogo ? top - logoH / 2f - 3 : top - 10;

        String l = fill(tpl.getHeaderLeft()), c = fill(tpl.getHeaderCenter()), r = fill(tpl.getHeaderRight());
        String pn = "HEADER_RIGHT".equals(tpl.getPageNumberPosition()) ? "{PAGE}" : null;
        float lx = left + ("HEADER_LEFT".equals(pos) && hasLogo ? logoW + 8 : 0);
        float rx = right - ("HEADER_RIGHT".equals(pos) && hasLogo ? logoW + 8 : 0);
        boolean logoCentre = "HEADER_CENTER".equals(pos) && hasLogo;
        boolean centreUsed = logoCentre || !blank(c);
        float slot = (right - left) / (centreUsed ? 3f : 2f) - 8;      // each slot keeps to its share
        text(cb, bold, 8.5f, l, false, Element.ALIGN_LEFT, lx, baseline, slot - (lx - left), page);
        if (!logoCentre) text(cb, bold, 8.5f, c, false, Element.ALIGN_CENTER, w / 2f, baseline, slot, page);
        text(cb, regular, 8.5f, r, pn != null, Element.ALIGN_RIGHT, rx, baseline, slot - (right - rx), page);

        if (Boolean.TRUE.equals(tpl.getHeaderRule())) {
            float y = Math.min(baseline - 7, hasLogo ? top - logoH - 4 : baseline - 7);
            rule(cb, left, right, Math.max(y, page.bodyTop() + 4));
        }
    }

    // ── Footer ────────────────────────────────────────────────────────────

    private void drawFooter(Page page) {
        PdfContentByte cb = page.canvas();
        float w = page.width(), left = page.left(), right = page.footRight(), baseline = page.footBase();

        if (Boolean.TRUE.equals(tpl.getFooterRule())) rule(cb, left, right, baseline + 10);

        String pos = nz(tpl.getPageNumberPosition(), "NONE");
        String l = fill(tpl.getFooterLeft()), c = fill(tpl.getFooterCenter()), r = fill(tpl.getFooterRight());
        boolean centreUsed = !blank(c) || "FOOTER_CENTER".equals(pos);
        float slot = (right - left) / (centreUsed ? 3f : 2f) - 8;
        text(cb, regular, 7.5f, l, "FOOTER_LEFT".equals(pos), Element.ALIGN_LEFT, left, baseline, slot, page);
        text(cb, regular, 7.5f, c, "FOOTER_CENTER".equals(pos), Element.ALIGN_CENTER, w / 2f, baseline, slot, page);
        text(cb, regular, 7.5f, r, "FOOTER_RIGHT".equals(pos), Element.ALIGN_RIGHT, right, baseline, slot, page);
    }

    // ── Watermark ─────────────────────────────────────────────────────────

    private void drawWatermark(PdfWriter writer, Document doc) throws Exception {
        String type = nz(tpl.getWatermarkType(), "NONE");
        if (!watermarkAllowed || "NONE".equals(type)) return;
        PdfContentByte cb = writer.getDirectContentUnder();
        float cx = doc.getPageSize().getWidth() / 2f, cy = doc.getPageSize().getHeight() / 2f;
        float angle = nzInt(tpl.getWatermarkAngle(), 45);
        PdfGState gs = new PdfGState();
        float op = Math.max(0.03f, Math.min(0.6f, nzInt(tpl.getWatermarkOpacity(), 18) / 100f));
        gs.setFillOpacity(op);
        cb.saveState();
        cb.setGState(gs);
        switch (type) {
            case "LOGO" -> {
                if (logo != null) {
                    Image img = Image.getInstance(logo);
                    float iw = doc.getPageSize().getWidth() * 0.5f;
                    float ih = img.getHeight() * (iw / img.getWidth());
                    img.scaleAbsolute(iw, ih);
                    img.setRotationDegrees(angle);
                    img.setAbsolutePosition(cx - img.getScaledWidth() / 2f, cy - img.getScaledHeight() / 2f);
                    cb.addImage(img);
                }
            }
            case "TEXT" -> {
                String t = fill(tpl.getWatermarkText());
                if (t != null && !t.isBlank()) {
                    cb.beginText();
                    cb.setColorFill(new Color(150, 150, 150));
                    // Fit the text: ~75% of the page width when flat, of the shorter side × 1.1 when diagonal.
                    float pw = doc.getPageSize().getWidth(), ph = doc.getPageSize().getHeight();
                    float room = angle == 0 ? pw * 0.75f : Math.min(pw, ph) * 1.1f;
                    float size = Math.max(14, Math.min(72, room / Math.max(1f, PdfText.width(bold, 1f, t))));
                    PdfText.show(cb, bold, size, new Color(150, 150, 150), Element.ALIGN_CENTER, t, cx, cy, angle);
                    cb.endText();
                }
            }
            default -> {   // USER_STAMP: who printed it and when (ALCOA+ traceability)
                cb.beginText();
                cb.setColorFill(new Color(170, 170, 170));
                PdfText.show(cb, bold, 40, new Color(170, 170, 170), Element.ALIGN_CENTER, viewer, cx, cy + 24, angle);
                cb.setFontAndSize(bold, 20);
                cb.showTextAligned(Element.ALIGN_CENTER, stampTime, cx, cy - 20, angle);
                cb.endText();
            }
        }
        cb.restoreState();
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    /**
     * Draw one header/footer slot within {@code maxW} points. With
     * {@code withPage} the page number (in the template's format) follows
     * the text; its total is a placeholder filled when the document closes.
     * Too-long text is first shrunk (down to 6 pt), then cut with "…".
     */
    private void text(PdfContentByte cb, BaseFont font, float size, String userText, boolean withPage,
                      int align, float x, float y, float maxW, Page page) {
        String txt = userText == null ? "" : userText;
        withPage = withPage && page.total() != 0;
        if (txt.isBlank() && !withPage) return;
        String pageBefore = "", pageAfter = "";
        boolean withTotal = false;
        if (withPage) {
            String num = nz(tpl.getPageNumberFormat(), "Page {n} of {total}")
                    .replace("{n}", String.valueOf(page.number()));
            if (page.total() != LATER) num = num.replace("{total}", String.valueOf(page.total()));
            int t = num.indexOf("{total}");
            if (t >= 0) {
                withTotal = true;
                pageBefore = num.substring(0, t);
                pageAfter = num.substring(t + "{total}".length());
            } else {
                pageBefore = num;
            }
            if (!txt.isBlank()) pageBefore = "  ·  " + pageBefore;
        }
        float fs = size;
        float width = measure(font, fs, txt, pageBefore, pageAfter, withTotal);
        if (width > maxW && maxW > 0) {
            fs = Math.max(6f, fs * maxW / width);
            width = measure(font, fs, txt, pageBefore, pageAfter, withTotal);
            while (width > maxW && txt.length() > 1) {
                txt = txt.substring(0, txt.length() - 2).stripTrailing() + "…";
                if (txt.length() <= 2) break;
                width = measure(font, fs, txt, pageBefore, pageAfter, withTotal);
            }
        }
        String before = txt + pageBefore;
        float x0 = switch (align) {
            case Element.ALIGN_CENTER -> x - width / 2f;
            case Element.ALIGN_RIGHT -> x - width;
            default -> x;
        };
        cb.beginText();
        PdfText.show(cb, font, fs, new Color(90, 90, 90), Element.ALIGN_LEFT, before, x0, y, 0);
        cb.endText();
        if (withTotal) {
            float tx = x0 + PdfText.width(font, fs, before);
            cb.saveState();
            cb.addTemplate(total, fs / 7.5f, 0, 0, fs / 7.5f, tx, y - 1.5f);
            cb.restoreState();
            if (!pageAfter.isEmpty()) {
                cb.beginText();
                cb.setFontAndSize(font, fs);
                cb.setColorFill(new Color(90, 90, 90));
                cb.setTextMatrix(tx + font.getWidthPoint("000", fs), y);
                cb.showText(pageAfter);
                cb.endText();
            }
        }
    }

    private static float measure(BaseFont f, float size, String txt, String pb, String pa, boolean withTotal) {
        return PdfText.width(f, size, txt + pb + pa) + (withTotal ? f.getWidthPoint("000", size) : 0);
    }

    private void rule(PdfContentByte cb, float x1, float x2, float y) {
        cb.saveState();
        cb.setColorStroke(accent());
        cb.setLineWidth(0.7f);
        cb.moveTo(x1, y);
        cb.lineTo(x2, y);
        cb.stroke();
        cb.restoreState();
    }

    private Color accent() {
        try { return Color.decode(nz(tpl.getAccentColor(), "#1F4E79")); }
        catch (Exception e) { return new Color(31, 78, 121); }
    }

    /** Replace {company} {title} {module} {record} {date} {user}. */
    private String fill(String s) {
        if (s == null) return null;
        String out = s;
        for (var e : tokens.entrySet()) out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        return out.replaceAll("\\s*·\\s*$", "").trim();
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }
    private static String nz(String s, String d) { return s == null || s.isBlank() ? d : s; }
    private static int nzInt(Integer i, int d) { return i == null ? d : i; }
}
