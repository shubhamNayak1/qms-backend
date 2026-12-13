package com.qms.module.qms.common.export;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfGState;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import lombok.extern.slf4j.Slf4j;

import java.awt.Color;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Phase 4 Stage 5A — diagonal watermark stamped on every page of a QMS PDF.
 *
 * Line 1 shows the username (viewer or exporter), line 2 shows the ISO
 * timestamp at render time. The watermark rotates 45° about the page
 * centre at ~40 pt, light grey with 18 % opacity — visible enough to
 * deter screenshot-fraud (ALCOA+ traceability) without smothering the
 * content.
 *
 * Stateless after onOpenDocument resolves the BaseFont; one instance is
 * created per PDF render. Register alongside existing header/footer
 * events — order doesn't matter as watermark paint is a separate layer.
 */
@Slf4j
public final class PdfWatermark extends PdfPageEventHelper {

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String   username;
    private final String   timestamp;
    private BaseFont       font;

    public PdfWatermark(String username) {
        this.username  = username == null || username.isBlank() ? "SYSTEM" : username;
        this.timestamp = TS_FMT.format(LocalDateTime.now());
    }

    @Override
    public void onOpenDocument(PdfWriter writer, Document doc) {
        try {
            font = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
        } catch (Exception e) {
            log.warn("Watermark BaseFont init failed: {}", e.getMessage());
        }
    }

    @Override
    public void onEndPage(PdfWriter writer, Document doc) {
        if (font == null) return;

        PdfContentByte cb = writer.getDirectContentUnder();
        PdfGState gs = new PdfGState();
        gs.setFillOpacity(0.18f);
        cb.saveState();
        cb.setGState(gs);

        float cx = (doc.getPageSize().getLeft() + doc.getPageSize().getRight())  / 2f;
        float cy = (doc.getPageSize().getTop()  + doc.getPageSize().getBottom()) / 2f;

        cb.beginText();
        cb.setFontAndSize(font, 40);
        cb.setColorFill(Color.LIGHT_GRAY);
        // Line 1 — username, slightly above page centre
        cb.showTextAligned(Element.ALIGN_CENTER, username, cx, cy + 24, 45);
        cb.setFontAndSize(font, 20);
        // Line 2 — timestamp, below the username
        cb.showTextAligned(Element.ALIGN_CENTER, timestamp, cx, cy - 20, 45);
        cb.endText();
        cb.restoreState();
    }
}
