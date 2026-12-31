package com.lowagie.text.pdf;

import java.io.IOException;

/**
 * A font for scripts whose letters change shape next to each other, such as Hindi. The library draws the joined
 * letters but measures the single ones, which leaves gaps; this one measures what is drawn. It is in the
 * library's package because the class it extends is only visible there.
 */
public final class ShapedFont extends TrueTypeFontUnicode {

    private final boolean shaped;

    /** @param file a font on the class path */
    public ShapedFont(String file) throws IOException {
        super(file, IDENTITY_H, EMBEDDED, null, false);
        boolean ok = false;
        try {
            LayoutProcessor.enable();
            LayoutProcessor.loadFont(this, file);
            ok = LayoutProcessor.supportsFont(this) && LayoutProcessor.computeGlyphVector(this, 10, "क्षे").getNumGlyphs() > 0;
        } catch (Exception | LinkageError ex) {   // a server without font support: every letter is there, but not joined
            org.slf4j.LoggerFactory.getLogger(ShapedFont.class).warn("Letters of {} can't be joined on this server: {}", file, ex.toString());
        }
        shaped = ok;
    }

    @Override
    public int getWidth(String text) {
        return shaped && text != null && text.length() > 1
                ? (int) Math.ceil(LayoutProcessor.computeGlyphVector(this, 1000, text).getLogicalBounds().getWidth()) : super.getWidth(text);
    }
}
