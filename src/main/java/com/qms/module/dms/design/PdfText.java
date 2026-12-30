package com.qms.module.dms.design;

import com.lowagie.text.Chunk;
import com.lowagie.text.Font;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;

import java.awt.Color;
import java.text.Normalizer;
import java.util.*;

/**
 * Text with the fonts every PDF reader has. Signs that Helvetica lacks (≤ ≥ → Greek letters, ticks) come from
 * the Symbol and Dingbats fonts; {@link #missing} tells which ones none of them has.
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

    private final BaseFont[] plain, bold, italic, both, mono;

    public PdfText() {
        try {
            BaseFont symbol = BaseFont.createFont(BaseFont.SYMBOL, BaseFont.SYMBOL, BaseFont.NOT_EMBEDDED);
            BaseFont signs = BaseFont.createFont(BaseFont.ZAPFDINGBATS, BaseFont.ZAPFDINGBATS, BaseFont.NOT_EMBEDDED);
            plain  = new BaseFont[]{latin(BaseFont.HELVETICA), symbol, signs};
            bold   = new BaseFont[]{latin(BaseFont.HELVETICA_BOLD), symbol, signs};
            italic = new BaseFont[]{latin(BaseFont.HELVETICA_OBLIQUE), symbol, signs};
            both   = new BaseFont[]{latin(BaseFont.HELVETICA_BOLDOBLIQUE), symbol, signs};
            mono   = new BaseFont[]{latin(BaseFont.COURIER), symbol, signs};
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
        StringBuilder run = new StringBuilder();
        BaseFont font = null;
        boolean low = false;
        BaseFont[] fonts = look.isMono() ? mono : look.isBold() ? (look.isItalic() ? both : bold) : look.isItalic() ? italic : plain;
        for (char c : clean(text).toCharArray()) {
            boolean index = c >= '\u2080' && c <= '\u2089';
            char shown = index ? (char) ('0' + c - '\u2080') : c;
            BaseFont has = fontOf(shown, fonts);
            if (has == null) { shown = '?'; has = fonts[0]; }
            if (has != font || index != low) {
                add(out, run, font, look, low);
                font = has; low = index;
            }
            run.append(shown);
        }
        add(out, run, font, look, low);
        return out;
    }

    public Phrase phrase(String text, Look look) {
        Phrase p = new Phrase(look.size() * 1.35f);
        p.addAll(chunks(text == null ? "" : text, look));
        return p;
    }

    private static void add(List<Chunk> out, StringBuilder run, BaseFont font, Look look, boolean low) {
        if (run.isEmpty()) return;
        Chunk c = new Chunk(run.toString(), new Font(font, low ? look.size() * 0.7f : look.size(), Font.NORMAL, look.colour()));
        if (look.underline()) c.setUnderline(0.6f, -1.8f);
        if (look.strike()) c.setUnderline(0.6f, look.size() * 0.3f);
        if (look.background() != null) c.setBackground(look.background(), 0, 1.5f, 0, 1.5f);
        if (low || look.rise() != 0) c.setTextRise(low ? -look.size() * 0.15f : look.rise());
        if (look.link() != null) c.setAnchor(look.link());
        out.add(c);
        run.setLength(0);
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
