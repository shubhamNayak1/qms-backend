package com.qms.common.util;

import com.lowagie.text.Chunk;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPRow;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.ShapedFont;

import java.awt.Color;
import java.text.Normalizer;
import java.util.*;

/**
 * Text with the fonts every PDF reader has. Signs that Helvetica lacks (≤ ≥ → Greek letters, ticks) come from
 * the Symbol and Dingbats fonts, Hindi and the rupee sign from a font that comes with the application;
 * {@link #missing} tells which ones none of them has.
 */
public final class PdfText {

    private static final Map<Character, String> SAME = new HashMap<>();
    static {
        for (char c : new char[]{'\u2009', '\u200A', '\u202F', '\u2002', '\u2003', '\u2007', '\t', '\r', '\u2028'}) SAME.put(c, " ");
        for (char c : new char[]{'\u200B', '\u200C', '\u200D', '\uFEFF', '\u00AD', '\u2060', '\uFE0F'}) SAME.put(c, "");
        SAME.put('\u2010', "-"); SAME.put('\u2011', "-"); SAME.put('\u2015', "—"); SAME.put('\u2126', "Ω"); SAME.put('\u03BC', "µ");
        SAME.put('\u2610', "\u2751"); SAME.put('\u25A1', "\u2751"); SAME.put('\u2611', "\u2714"); SAME.put('\u2705', "\u2714"); SAME.put('\u274C', "\u2718");
        SAME.put('\u25AA', "\u25A0"); SAME.put('\u2103', "°C"); SAME.put('\u2109', "°F");
    }

    /** Hindi, Marathi and ₹. Its letters change shape next to each other, which ShapedFont takes care of. */
    private static final BaseFont HINDI = hindi();

    private static BaseFont hindi() {
        try {
            return new ShapedFont("fonts/NotoSansDevanagari.ttf");
        } catch (Exception ex) {
            throw new IllegalStateException("The Hindi font could not be loaded", ex);
        }
    }

    private static final PdfText SHARED = new PdfText();

    private final BaseFont[] plain, bold, italic, both, mono;

    public PdfText() {
        try {
            BaseFont symbol = BaseFont.createFont(BaseFont.SYMBOL, BaseFont.SYMBOL, BaseFont.NOT_EMBEDDED);
            BaseFont signs = BaseFont.createFont(BaseFont.ZAPFDINGBATS, BaseFont.ZAPFDINGBATS, BaseFont.NOT_EMBEDDED);
            plain  = new BaseFont[]{latin(BaseFont.HELVETICA), symbol, signs, HINDI};
            bold   = new BaseFont[]{latin(BaseFont.HELVETICA_BOLD), symbol, signs, HINDI};
            italic = new BaseFont[]{latin(BaseFont.HELVETICA_OBLIQUE), symbol, signs, HINDI};
            both   = new BaseFont[]{latin(BaseFont.HELVETICA_BOLDOBLIQUE), symbol, signs, HINDI};
            mono   = new BaseFont[]{latin(BaseFont.COURIER), symbol, signs, HINDI};
        } catch (Exception ex) {
            throw new IllegalStateException("The PDF fonts could not be loaded", ex);
        }
    }

    private static BaseFont latin(String name) throws Exception { return BaseFont.createFont(name, BaseFont.CP1252, BaseFont.NOT_EMBEDDED); }

    /** How a piece of text looks. */
    public record Look(float size, boolean isBold, boolean isItalic, boolean isMono, boolean underline, boolean strike,
                       Color colour, Color background, float rise, String link) {
        public static Look of(float size, boolean bold, Color colour) { return new Look(size, bold, false, false, false, false, colour, null, 0, null); }
    }

    public List<Chunk> chunks(String text, Look look) {
        List<Chunk> out = new ArrayList<>();
        BaseFont[] fonts = look.isMono() ? mono : look.isBold() ? (look.isItalic() ? both : bold) : look.isItalic() ? italic : plain;
        split(text, fonts, null, (run, font, low) -> add(out, run, font, look, low));
        return out;
    }

    private interface Piece { void take(String run, BaseFont font, boolean low); }

    /** Cuts the text where another font is needed; signs no font has become "?" and are added to {@code lost}. */
    private static void split(String text, BaseFont[] fonts, Set<Integer> lost, Piece piece) {
        StringBuilder run = new StringBuilder();
        BaseFont font = null;
        boolean low = false;
        for (int c : clean(text).codePoints().toArray()) {
            boolean index = c >= 0x2080 && c <= 0x2089;
            int shown = index ? '0' + c - 0x2080 : c;
            BaseFont has = shown > 0xFFFF ? null : font == HINDI && shown == ' ' ? HINDI : fontOf((char) shown, fonts);
            if (has == null) { if (lost != null) lost.add(c); shown = '?'; has = fonts[0]; }
            if (has != font || index != low) {
                if (!run.isEmpty()) piece.take(run.toString(), font, low);
                run.setLength(0);
                font = has; low = index;
            }
            run.append((char) shown);
        }
        if (!run.isEmpty()) piece.take(run.toString(), font, low);
    }

    public Phrase phrase(String text, Look look) {
        Phrase p = new Phrase(look.size() * 1.35f);
        p.addAll(chunks(text == null ? "" : text, look));
        return p;
    }

    private static void add(List<Chunk> out, String run, BaseFont font, Look look, boolean low) {
        Chunk c = chunk(run, font, low ? look.size() * 0.7f : look.size(), font == HINDI && look.isBold(), look.colour());
        if (look.underline()) c.setUnderline(0.6f, -1.8f);
        if (look.strike()) c.setUnderline(0.6f, look.size() * 0.3f);
        if (look.background() != null) c.setBackground(look.background(), 0, 1.5f, 0, 1.5f);
        if (low || look.rise() != 0) c.setTextRise(low ? -look.size() * 0.15f : look.rise());
        if (look.link() != null) c.setAnchor(look.link());
        out.add(c);
    }

    private static Chunk chunk(String run, BaseFont font, float size, boolean thick, Color colour) {
        Chunk c = new Chunk(run, new Font(font, size, thick ? Font.BOLD : Font.NORMAL, colour));
        if (font == HINDI) c.setSkew(0, 0);   // makes the library place this piece, and the one after it, where they belong
        return c;
    }

    // ── For PDFs made with plain Helvetica ────────────────────────────────

    private static boolean isPlain(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 0x7E && c != '\n' && (SAME.containsKey(c) || !SHARED.plain[0].charExists(c))) return false;
        }
        return true;
    }

    /** Gives every piece of text in this element, tables included, a font that has its signs. */
    static void fit(Element e, Set<Integer> lost) {
        if (e instanceof PdfPTable t) {
            for (Object row : t.getRows()) {
                for (PdfPCell cell : ((PdfPRow) row).getCells()) if (cell != null) fit(cell, lost);
            }
        } else if (e instanceof PdfPCell cell) {
            if (cell.getTable() != null) fit(cell.getTable(), lost);
            Phrase p = cell.getPhrase();
            if (p != null && fitted(p, lost)) cell.setPhrase(p);
            if (cell.getCompositeElements() != null) cell.getCompositeElements().forEach(x -> fit((Element) x, lost));
        } else if (e instanceof Phrase p) {
            fitted(p, lost);
        } else if (e instanceof com.lowagie.text.List l) {
            l.getItems().forEach(x -> fit((Element) x, lost));
        }
    }

    static boolean hasHindi(Element e) { return e.getChunks().stream().anyMatch(c -> ((Chunk) c).getFont().getBaseFont() == HINDI); }

    private static boolean fitted(Phrase p, Set<Integer> lost) {
        List<Element> now = new ArrayList<>();
        boolean changed = false;
        for (Object o : new ArrayList<Object>(p)) {
            if (o instanceof Chunk c && !isPlain(c.getContent())) { now.addAll(pieces(c, lost)); changed = true; }
            else {
                if (o instanceof Phrase inner) changed |= fitted(inner, lost); else fit((Element) o, lost);
                now.add((Element) o);
            }
        }
        if (changed) {
            p.clear();
            for (Element x : now) p.add(p.size(), x);
        }
        return changed;
    }

    private static List<Chunk> pieces(Chunk from, Set<Integer> lost) {
        Font f = from.getFont();
        boolean thick = f.isBold() || f.getFamilyname().toLowerCase().contains("bold")
                || f.getBaseFont() != null && f.getBaseFont().getPostscriptFontName().contains("Bold");
        float size = f.getCalculatedSize();
        List<Chunk> out = new ArrayList<>();
        split(from.getContent(), SHARED.plain, lost, (run, font, low) -> {
            Chunk c = font == SHARED.plain[0] && !low ? new Chunk(run, f)
                    : chunk(run, font == SHARED.plain[0] && thick ? SHARED.bold[0] : font, low ? size * 0.7f : size, font == HINDI && thick, f.getColor());
            if (from.getChunkAttributes() != null) from.getChunkAttributes().forEach((k, v) -> {
                if (c.getChunkAttributes() == null) c.setChunkAttributes(new HashMap<>());
                c.getChunkAttributes().putIfAbsent(k, v);
            });
            if (low) c.setTextRise(-size * 0.15f);
            out.add(c);
        });
        return out;
    }

    /** The phrase with fonts that have its signs. */
    public static Phrase fit(Phrase p) { fitted(p, null); return p; }

    /** One line at a fixed place, e.g. in a header. To be called between beginText and endText, with font and colour set. */
    public static void show(PdfContentByte cb, BaseFont font, float size, Color colour, int align, String text, float x, float y, float angle) {
        if (isPlain(text)) {
            cb.setFontAndSize(font, size);
            cb.setColorFill(colour);
            cb.showTextAligned(align, text, x, y, angle);
            return;
        }
        cb.endText();
        ColumnText.showTextAligned(cb, align, line(font, size, colour, text), x, y, angle);
        cb.beginText();
    }

    /** How long the line of {@link #show} gets. */
    public static float width(BaseFont font, float size, String text) {
        return isPlain(text) ? font.getWidthPoint(text, size) : ColumnText.getWidth(line(font, size, null, text));
    }

    private static Phrase line(BaseFont font, float size, Color colour, String text) {
        return fit(new Phrase(new Chunk(text, new Font(font, size, Font.NORMAL, colour))));
    }

    private static BaseFont fontOf(char c, BaseFont[] fonts) {
        if (c == '\n') return fonts[0];
        for (BaseFont f : fonts) if (f.charExists(c)) return f;
        return null;
    }

    static String clean(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : Normalizer.normalize(text, Normalizer.Form.NFC).toCharArray()) {
            String same = SAME.get(c);
            if (same != null) out.append(same); else out.append(c);
        }
        return out.toString();
    }

    /** The signs of this text that can't be written in a PDF, each once. */
    public Set<String> missing(String text) {
        Set<String> out = new LinkedHashSet<>();
        clean(text).codePoints().forEach(c -> {
            if (c >= 0x2080 && c <= 0x2089) return;
            if (c > 0xFFFF || fontOf((char) c, plain) == null) out.add(new String(Character.toChars(c)));
        });
        return out;
    }
}
