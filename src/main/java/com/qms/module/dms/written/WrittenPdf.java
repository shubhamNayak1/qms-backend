package com.qms.module.dms.written;

import com.qms.common.util.PdfDoc;
import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.qms.common.exception.AppException;
import com.qms.module.dms.design.PageDesign;
import com.qms.common.util.PdfText;
import com.qms.common.util.PdfText.Look;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Makes the PDF of a written document: numbered sections, with room for header, footer and stamp. */
final class WrittenPdf {

    private static final Color INK = new Color(28, 31, 36), LINE = new Color(150, 156, 165);
    private static final float SIZE = 10, SIDE = 54, INDENT = 20;
    private static final Pattern RGB = Pattern.compile("rgba?\\((\\d{1,3}),\\s*(\\d{1,3}),\\s*(\\d{1,3})");
    private static final Pattern INDENTED = Pattern.compile("ql-indent-(\\d)");
    private static final PdfText TEXT = new PdfText();

    private WrittenPdf() {}

    static byte[] make(String title, List<Section> sections) {
        Set<String> missing = new TreeSet<>();
        for (Section s : sections) { missing.addAll(TEXT.missing(s.title())); missing.addAll(TEXT.missing(WrittenHtml.body(s.html()).text())); }
        if (!missing.isEmpty()) {
            throw AppException.badRequest("These signs can't be shown in the PDF: " + String.join(" ", missing.stream().limit(15).toList())
                    + ". Replace them, or upload the document as a file.");
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document pdf = new PdfDoc(PageSize.A4, SIDE, SIDE, PageDesign.HEAD + PageDesign.TOP_STAMP + 4, PageDesign.FOOT + 8);
            PdfWriter writer = PdfWriter.getInstance(pdf, out);
            pdf.addTitle(title);
            pdf.open();
            for (int i = 0; i < sections.size(); i++) {
                Section s = sections.get(i);
                roomFor(pdf, writer, 60);
                Paragraph head = new Paragraph(17);
                head.addAll(TEXT.chunks((i + 1) + ". " + s.title(), Look.of(12.5f, true, INK)));
                head.setSpacingBefore(i == 0 ? 0 : 14);
                head.setSpacingAfter(5);
                pdf.add(head);
                for (com.lowagie.text.Element e : blocks(WrittenHtml.body(s.html()), pdf.right() - pdf.left(), SIZE)) {
                    if (e instanceof Paragraph p && p.getSpacingBefore() >= 8) roomFor(pdf, writer, 45);   // a heading stays with its text
                    pdf.add(e);
                }
            }
            pdf.close();
            return out.toByteArray();
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            throw AppException.internalError("The PDF could not be made: " + ex.getMessage());
        }
    }

    private static void roomFor(Document pdf, PdfWriter writer, float height) {
        if (writer.getVerticalPosition(true) - height < pdf.bottom()) pdf.newPage();
    }

    // ─── Paragraphs, lists, tables, pictures ──────────────────

    private static List<com.lowagie.text.Element> blocks(Element parent, float width, float size) {
        List<com.lowagie.text.Element> out = new ArrayList<>();
        Paragraph loose = null;   // text that stands outside a paragraph
        for (Node n : parent.childNodes()) {
            if (n instanceof TextNode t && t.isBlank()) continue;
            String tag = n instanceof Element e ? e.normalName() : "#text";
            if (!Set.of("p", "div", "h1", "h2", "h3", "ol", "ul", "blockquote", "pre", "table", "img").contains(tag)) {
                if (loose == null) out.add(loose = new Paragraph(size * 1.45f));
                inline(n, plain(size), loose);
                continue;
            }
            loose = null;
            Element e = (Element) n;
            switch (tag) {
                case "h1" -> paragraph(e, bold(size + 2.5f), 10, 4, width, out);
                case "h2" -> paragraph(e, bold(size + 1.5f), 9, 3, width, out);
                case "h3" -> paragraph(e, bold(size + 0.5f), 8, 3, width, out);
                case "blockquote" -> {
                    int from = out.size();
                    paragraph(e, new Look(size, false, true, false, false, false, new Color(85, 90, 98), null, 0, null), 2, 6, width, out);
                    for (var b : out.subList(from, out.size())) if (b instanceof Paragraph p) p.setIndentationLeft(18);
                }
                case "pre" -> paragraph(e, new Look(size - 1, false, false, true, false, false, INK, null, 0, null), 0, 4, width, out);
                case "div" -> {
                    if (e.hasClass("ql-code-block")) paragraph(e, new Look(size - 1, false, false, true, false, false, INK, null, 0, null), 0, 0, width, out);
                    else out.addAll(blocks(e, width, size));
                }
                case "ol", "ul" -> list(e, 0, width, size, out);
                case "table" -> out.add(table(e, width, size));
                case "img" -> out.add(picture(e, width));
                default -> paragraph(e, plain(size), 0, 5, width, out);
            }
        }
        return out;
    }

    /** A paragraph; a picture in it ends the line and stands on its own. */
    private static void paragraph(Element e, Look look, float before, float after, float width, List<com.lowagie.text.Element> out) {
        Matcher m = INDENTED.matcher(e.className());
        float left = m.find() ? INDENT * Integer.parseInt(m.group(1)) : 0;
        List<com.lowagie.text.Element> parts = new ArrayList<>();
        collect(e, look, parts, width - left);
        if (parts.isEmpty()) parts.add(new Paragraph(look.size() * 1.45f, " "));   // an empty line
        for (com.lowagie.text.Element part : parts) {
            if (part instanceof Paragraph p) { p.setAlignment(align(e)); p.setIndentationLeft(left); }
            else if (part instanceof Image i) i.setAlignment(align(e) == com.lowagie.text.Element.ALIGN_JUSTIFIED ? com.lowagie.text.Element.ALIGN_LEFT : align(e));
        }
        if (parts.get(0) instanceof Paragraph p) p.setSpacingBefore(before);
        if (parts.get(parts.size() - 1) instanceof Paragraph p) p.setSpacingAfter(after);
        out.addAll(parts);
    }

    private static void collect(Element e, Look look, List<com.lowagie.text.Element> parts, float width) {
        Paragraph p = null;
        for (Node n : e.childNodes()) {
            if (n instanceof Element c && c.normalName().equals("img")) { parts.add(picture(c, width)); p = null; continue; }
            if (n instanceof Element c && !c.select("img").isEmpty()) { collect(c, with(c, look), parts, width); p = null; continue; }
            if (n instanceof Element c && c.normalName().equals("br") && e.childNodeSize() == 1) return;
            if (p == null) parts.add(p = new Paragraph(look.size() * 1.45f));
            inline(n, look, p);
        }
    }

    private static int align(Element e) {
        return e.hasClass("ql-align-center") ? com.lowagie.text.Element.ALIGN_CENTER : e.hasClass("ql-align-right") ? com.lowagie.text.Element.ALIGN_RIGHT
                : e.hasClass("ql-align-justify") ? com.lowagie.text.Element.ALIGN_JUSTIFIED : com.lowagie.text.Element.ALIGN_LEFT;
    }

    /** The editor keeps all levels in one list and says level and kind on each entry. */
    private static void list(Element list, int level, float width, float size, List<com.lowagie.text.Element> out) {
        int[] count = new int[12];
        for (Element li : list.children()) {
            if (!li.normalName().equals("li")) continue;
            Matcher m = INDENTED.matcher(li.className());
            int at = Math.min(9, level + (m.find() ? Integer.parseInt(m.group(1)) : 0));
            String kind = li.attr("data-list");
            boolean bullet = kind.isEmpty() ? list.normalName().equals("ul") : kind.equals("bullet");
            for (int i = at + 1; i < count.length; i++) count[i] = 0;
            String mark = kind.equals("checked") ? "\u2611" : kind.equals("unchecked") ? "\u2610" : bullet ? "•" : number(++count[at], at);
            ListItem item = new ListItem(size * 1.45f);
            List<com.lowagie.text.Element> more = new ArrayList<>();
            for (Node n : li.childNodes()) {
                if (n instanceof Element c && (c.normalName().equals("ol") || c.normalName().equals("ul"))) list(c, at + 1, width, size, more);
                else if (n instanceof Element c && c.normalName().equals("img")) more.add(picture(c, width - INDENT * (at + 1)));
                else inline(n, plain(size), item);
            }
            if (item.isEmpty()) item.addAll(TEXT.chunks(" ", plain(size)));
            item.setAlignment(align(li));
            item.setSpacingAfter(2);
            com.lowagie.text.List one = new com.lowagie.text.List(false, INDENT);
            one.setIndentationLeft(INDENT * at);
            item.setListSymbol(TEXT.chunks(mark, plain(size)).get(0));   // the first one set stays
            one.add(item);
            out.add(one);
            out.addAll(more);
        }
        out.add(new Paragraph(4, " "));
    }

    /** 1. on the first level, a. on the second, i. on the third, and again. */
    static String number(int n, int level) {
        return switch (level % 3) {
            case 1 -> { StringBuilder s = new StringBuilder(); for (int x = n; x > 0; x = (x - 1) / 26) s.insert(0, (char) ('a' + (x - 1) % 26)); yield s + "."; }
            case 2 -> {
                StringBuilder s = new StringBuilder();
                int[] v = {100, 90, 50, 40, 10, 9, 5, 4, 1}; String[] r = {"c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
                int rest = n;
                for (int i = 0; i < v.length; i++) while (rest >= v[i]) { s.append(r[i]); rest -= v[i]; }
                yield s + ".";
            }
            default -> n + ".";
        };
    }

    private static PdfPTable table(Element table, float width, float size) {
        List<Element> rows = table.select("tr");
        int columns = Math.max(1, rows.stream().mapToInt(r -> r.childrenSize()).max().orElse(1));
        PdfPTable out = new PdfPTable(columns);
        out.setWidthPercentage(100);
        out.setSpacingBefore(4);
        out.setSpacingAfter(8);
        out.setSplitLate(false);
        for (Element row : rows) {
            for (int i = 0; i < columns; i++) {
                PdfPCell cell = new PdfPCell();
                cell.setPadding(5);
                cell.setPaddingTop(1);
                cell.setBorderColor(LINE);
                cell.setBorderWidth(0.6f);
                if (i < row.childrenSize()) {
                    Element td = row.child(i);
                    boolean nested = td.children().stream().anyMatch(c -> Set.of("p", "ol", "ul", "img", "h1", "h2", "h3").contains(c.normalName()));
                    List<com.lowagie.text.Element> in = nested ? blocks(td, width / columns - 10, size - 0.5f) : new ArrayList<>();
                    if (!nested) paragraph(td, td.normalName().equals("th") ? bold(size - 0.5f) : plain(size - 0.5f), 0, 0, width / columns - 10, in);
                    in.forEach(cell::addElement);
                }
                out.addCell(cell);
            }
        }
        return out;
    }

    private static Image picture(Element img, float width) {
        Image i = WrittenHtml.picture(img);
        float wanted = i.getWidth() * 0.75f;   // pixels to points
        try { if (!img.attr("width").isBlank()) wanted = Float.parseFloat(img.attr("width").replace("px", "")) * 0.75f; } catch (NumberFormatException ignored) { /* its own size */ }
        float w = Math.max(10, Math.min(wanted, width));
        i.scaleToFit(w, 520);
        i.setSpacingBefore(4);
        i.setSpacingAfter(6);
        return i;
    }

    // ─── Text ─────────────────────────────────────────────────

    private static Look plain(float size) { return Look.of(size, false, INK); }
    private static Look bold(float size) { return Look.of(size, true, INK); }

    private static void inline(Node n, Look look, Phrase to) {
        if (n instanceof TextNode t) { to.addAll(TEXT.chunks(t.getWholeText().replace('\n', ' '), look)); return; }
        if (!(n instanceof Element e)) return;
        if (e.normalName().equals("br")) { to.add(new Chunk("\n")); return; }
        Look own = with(e, look);
        for (Node c : e.childNodes()) inline(c, own, to);
    }

    private static Look with(Element e, Look l) {
        float size = l.size(), rise = l.rise();
        boolean bold = l.isBold(), italic = l.isItalic(), under = l.underline(), strike = l.strike();
        Color colour = l.colour(), back = l.background();
        String link = l.link();
        switch (e.normalName()) {
            case "strong", "b" -> bold = true;
            case "em", "i" -> italic = true;
            case "u" -> under = true;
            case "s" -> strike = true;
            case "sub" -> { rise -= size * 0.15f; size *= 0.7f; }
            case "sup" -> { rise += size * 0.35f; size *= 0.7f; }
            case "a" -> { if (!e.attr("href").isBlank()) { link = e.attr("href"); under = true; colour = new Color(30, 80, 170); } }
            default -> { }
        }
        if (e.hasClass("ql-size-small")) size *= 0.8f;
        if (e.hasClass("ql-size-large")) size *= 1.35f;
        if (e.hasClass("ql-size-huge")) size *= 1.9f;
        for (String rule : e.attr("style").split(";")) {
            String[] kv = rule.split(":", 2);
            if (kv.length < 2) continue;
            Color c = colour(kv[1].trim());
            if (c == null) continue;
            if (kv[0].trim().equalsIgnoreCase("color")) colour = c;
            if (kv[0].trim().equalsIgnoreCase("background-color")) back = c;
        }
        return new Look(size, bold, italic, l.isMono(), under, strike, colour, back, rise, link);
    }

    private static Color colour(String css) {
        if (css.matches("#[0-9A-Fa-f]{6}")) return Color.decode(css);
        Matcher m = RGB.matcher(css);
        if (m.find()) return new Color(Math.min(255, Integer.parseInt(m.group(1))), Math.min(255, Integer.parseInt(m.group(2))), Math.min(255, Integer.parseInt(m.group(3))));
        return css.equals("white") ? Color.WHITE : null;
    }
}
