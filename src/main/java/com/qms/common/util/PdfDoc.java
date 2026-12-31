package com.qms.common.util;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * A PDF whose text may have any sign: Hindi, ₹, ≤ and so on get a font that has them. If a sign can't be
 * printed at all, the page shows "?" and the last lines of the PDF say so, so that nobody takes the printout
 * for a complete one.
 */
public class PdfDoc extends Document {

    private final Set<Integer> lost = new TreeSet<>();

    public PdfDoc(Rectangle size, float left, float right, float top, float bottom) { super(size, left, right, top, bottom); }

    @Override
    public boolean add(Element element) {
        PdfText.fit(element, lost);
        return super.add((element instanceof Phrase || element instanceof com.lowagie.text.List) && PdfText.hasHindi(element) ? framed(element) : element);
    }

    /** In a cell without borders: lines written directly on the page lose their place after joined Hindi letters. */
    private static PdfPTable framed(Element e) {
        PdfPTable t = new PdfPTable(1);
        t.setWidthPercentage(100);
        t.setSplitLate(false);
        if (e instanceof Paragraph p) {
            t.setSpacingBefore(p.getSpacingBefore());
            t.setSpacingAfter(p.getSpacingAfter());
            t.setKeepTogether(p.getKeepTogether());
            p.setSpacingBefore(0);
            p.setSpacingAfter(0);
        }
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(0);
        cell.setPaddingBottom(3);
        cell.addElement(e);
        t.addCell(cell);
        return t;
    }

    @Override
    public void close() {
        if (isOpen() && !lost.isEmpty()) {
            Paragraph note = new Paragraph("Some signs can't be printed and are shown as \"?\": "
                    + lost.stream().limit(20).map(c -> String.format("U+%04X", c)).collect(Collectors.joining(", "))
                    + (lost.size() > 20 ? " and others" : "") + ". The record on the screen shows them.", FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8));
            note.setSpacingBefore(12);
            lost.clear();
            super.add(note);
        }
        super.close();
    }
}
