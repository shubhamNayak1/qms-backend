package com.qms.common.util;

import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.PdfWriter;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class PdfDocTest {

    private static String printed(String text) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfDoc doc = new PdfDoc(PageSize.A4, 30, 30, 30, 30);
        PdfWriter.getInstance(doc, out);
        doc.open();
        doc.add(new Paragraph(text));
        PdfPTable t = new PdfPTable(1);
        t.addCell(new Phrase("In a cell: " + text));
        doc.add(t);
        doc.close();
        return new PdfTextExtractor(new PdfReader(out.toByteArray())).getTextFromPage(1);
    }

    @Test
    void rupeesAndLimitsArePrinted() throws Exception {
        assertThat(printed("Loss ₹ 500, limit ≤ 25 °C")).contains("₹", "500", "25 °C").doesNotContain("?", "can't be printed");
    }

    @Test
    void aSignWithoutAFontIsReported() throws Exception {
        assertThat(printed("Batch 中")).contains("Batch ?").contains("U+4E2D");
    }

    @Test
    void hindiIsMeasuredAsItIsDrawn() {
        assertThat(new PdfText().missing("तापमान विचलन क्षेत्र ₹")).isEmpty();
    }
}
