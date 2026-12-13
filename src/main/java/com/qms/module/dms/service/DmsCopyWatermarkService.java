package com.qms.module.dms.service;

import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfGState;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.PdfStamper;
import com.qms.common.exception.AppException;
import com.qms.module.dms.enums.DocumentCopyType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Phase 4 Stage 8A (UR-10) — stamp a DMS PDF with a copy-type watermark.
 *
 * <p>Uses OpenPDF's {@link PdfStamper} to layer a diagonal banner + per-page
 * footer onto an existing PDF without re-rendering the body. The service is
 * stateless — one call = one buffer. Shares the opacity / 45° / colour choices
 * with the Phase 4 Stage 5A {@code PdfWatermark} so the two layers compose
 * cleanly: the 5A base watermark attributes the viewer; the copy stamp
 * declares the distribution flavour.
 *
 * <p>Only PDFs are accepted. Non-PDF uploads throw {@link AppException#badRequest}
 * so there is no ambiguity — a Word / Excel document cannot be a controlled copy
 * without a conversion step the caller controls.
 */
@Slf4j
@Service
public class DmsCopyWatermarkService {

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Stamp the supplied PDF with the requested copy-type banner.
     *
     * @param pdfInput    raw PDF bytes, served from storage
     * @param type        CONTROLLED / UNCONTROLLED / DISPLAY
     * @param recipient   recipient name — required for CONTROLLED, ignored otherwise
     * @param docNumber   document number for the footer serial
     * @param version     version string for the footer serial
     * @param viewer      username viewing / exporting; blank → SYSTEM
     * @return re-serialised PDF bytes carrying the stamp on every page
     */
    public byte[] stamp(InputStream pdfInput,
                        DocumentCopyType type,
                        String recipient,
                        String docNumber,
                        String version,
                        String viewer) {
        if (type == null) {
            throw AppException.badRequest("Copy type is required.");
        }
        if (type.requiresRecipient() && (recipient == null || recipient.isBlank())) {
            throw AppException.badRequest("CONTROLLED copies require a recipient name.");
        }
        String banner       = bannerFor(type, recipient);
        String footerSerial = footerFor(type, docNumber, version, recipient, viewer);

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfReader  reader  = new PdfReader(pdfInput);
            PdfStamper stamper = new PdfStamper(reader, out);
            BaseFont   font    = BaseFont.createFont(
                    BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);

            int pages = reader.getNumberOfPages();
            for (int p = 1; p <= pages; p++) {
                PdfContentByte over = stamper.getOverContent(p);
                over.saveState();

                // ── Diagonal banner across the page centre ──────────
                PdfGState bannerGs = new PdfGState();
                bannerGs.setFillOpacity(opacityFor(type));
                over.setGState(bannerGs);
                over.beginText();
                over.setFontAndSize(font, 46);
                over.setColorFill(colourFor(type));
                float cx = (reader.getPageSize(p).getLeft() + reader.getPageSize(p).getRight())  / 2f;
                float cy = (reader.getPageSize(p).getTop()  + reader.getPageSize(p).getBottom()) / 2f;
                over.showTextAligned(com.lowagie.text.Element.ALIGN_CENTER, banner, cx, cy, 45);
                over.endText();

                // ── Per-page footer serial — small, readable, forensic ──
                over.beginText();
                over.setFontAndSize(font, 8);
                over.setColorFill(Color.DARK_GRAY);
                float fx = reader.getPageSize(p).getLeft() + 24;
                float fy = reader.getPageSize(p).getBottom() + 14;
                over.showTextAligned(com.lowagie.text.Element.ALIGN_LEFT, footerSerial, fx, fy, 0);
                over.endText();

                over.restoreState();
            }
            stamper.close();
            reader.close();
            return out.toByteArray();
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("PDF stamp failed: {}", ex.getMessage());
            throw AppException.badRequest("Unable to stamp the document — is it a valid PDF? ("
                    + ex.getMessage() + ")");
        }
    }

    // ── Presentation helpers ────────────────────────────────────────

    private String bannerFor(DocumentCopyType type, String recipient) {
        return switch (type) {
            case CONTROLLED   -> "CONTROLLED COPY — " + recipient.toUpperCase();
            case UNCONTROLLED -> "UNCONTROLLED COPY — FOR REFERENCE ONLY";
            case DISPLAY      -> "DISPLAY COPY — NOT FOR DISTRIBUTION";
        };
    }

    private String footerFor(DocumentCopyType type,
                             String docNumber, String version,
                             String recipient, String viewer) {
        String who = (viewer == null || viewer.isBlank()) ? "SYSTEM" : viewer;
        String ts  = TS_FMT.format(LocalDateTime.now());
        String base = docNumber + " v" + version + " · " + type.name()
                + " · issued " + ts + " · retrieved by " + who;
        if (type.requiresRecipient()) {
            base += " · recipient " + recipient;
        }
        return base;
    }

    /**
     * CONTROLLED needs to be unmistakable even through a photocopy, so the
     * banner is slightly more opaque than the reference / display copies.
     */
    private float opacityFor(DocumentCopyType type) {
        return switch (type) {
            case CONTROLLED   -> 0.22f;
            case UNCONTROLLED -> 0.18f;
            case DISPLAY      -> 0.18f;
        };
    }

    private Color colourFor(DocumentCopyType type) {
        return switch (type) {
            case CONTROLLED   -> new Color(176,  32,  32);   // dark red — "official"
            case UNCONTROLLED -> Color.LIGHT_GRAY;
            case DISPLAY      -> new Color( 64, 96, 160);    // slate blue — board display
        };
    }
}
