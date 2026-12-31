package com.qms.module.admin.pdftemplate.service;

import com.qms.common.util.PdfDoc;
import com.qms.common.product.Products;
import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.qms.common.exception.AppException;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.admin.pdftemplate.repository.PdfTemplateRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.export.TenantPdfBranding;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Admin-designed PDF templates.
 *
 * One row per area (COMMON = default for every PDF, plus CAPA, DEVIATION,
 * INCIDENT, MARKET_COMPLAINT, CHANGE_CONTROL, DOCUMENTS, REPORTS, MANAGEMENT_REVIEW).
 * {@link #resolve(String)} returns the row for an area, falling back to
 * COMMON and then a built-in default, so PDF writers never fail on admin
 * state. {@link #decorator} gives every writer the same page furniture
 * (logo, header, footer, page numbers, watermark) from that row.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PdfTemplateService {

    /** Documents of the DMS. They carry their own stamps, so the watermark is not used there. */
    public static final String DOCUMENTS = "DOCUMENTS";

    /** Areas that produce PDFs, in display order. */
    public static final List<String> AREAS = List.of("COMMON", "CAPA", "DEVIATION", "INCIDENT",
            "MARKET_COMPLAINT", "CHANGE_CONTROL", DOCUMENTS, "REPORTS", "MANAGEMENT_REVIEW");

    private static final int MAX_LOGO_BYTES = 500 * 1024;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MMM-yyyy");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final PdfTemplate SAFE_DEFAULT = PdfTemplate.builder()
            .module("COMMON")
            .coverTitle("QMS report")
            .coverSubtitle("Confidential — internal use only")
            .headerLeft("{company}").headerRight("{title}")
            .footerLeft("Generated via the QMS. Do not distribute.").footerCenter("Printed by {user} on {date}")
            .includeCover(false)
            .enabled(true)
            .build();

    private final PdfTemplateRepository repo;
    private final TenantPdfBranding tenantBranding;
    private final OrgSecurityService orgSecurity;
    private final Products products;

    /** Global kill-switch for watermarks (existing property). */
    @Value("${qms.pdf.watermark-enabled:true}")
    private boolean watermarkEnabled;

    @Transactional(readOnly = true)
    public List<PdfTemplate> listAll() {
        return repo.findAllByIsDeletedFalseOrderByModuleAsc().stream().map(this::named).toList();
    }

    /** Public resolver used by every PDF writer. Never returns null. */
    @Transactional(readOnly = true)
    public PdfTemplate resolve(String module) {
        String m = module == null ? "COMMON" : module.toUpperCase();
        Optional<PdfTemplate> specific = repo.findByModuleAndIsDeletedFalse(m)
                .filter(t -> Boolean.TRUE.equals(t.getEnabled()));
        if (specific.isPresent()) return named(specific.get());
        return repo.findByModuleAndIsDeletedFalse("COMMON")
                .filter(t -> Boolean.TRUE.equals(t.getEnabled()))
                .map(this::named).orElse(SAFE_DEFAULT);
    }

    /** The standard texts say "Baseras QMS"; an installation with fewer products shows its own name. The row itself stays as it is. */
    private PdfTemplate named(PdfTemplate t) {
        if ("Baseras QMS".equals(products.appName())) return t;
        PdfTemplate shown = new PdfTemplate();
        shown.setId(t.getId());
        shown.setModule(t.getModule());
        copy(t, shown);
        shown.setCoverTitle(products.named(t.getCoverTitle()));
        shown.setCoverSubtitle(products.named(t.getCoverSubtitle()));
        shown.setHeaderLine(products.named(t.getHeaderLine()));
        shown.setFooterLine(products.named(t.getFooterLine()));
        shown.setHeaderLeft(products.named(t.getHeaderLeft()));
        shown.setHeaderCenter(products.named(t.getHeaderCenter()));
        shown.setHeaderRight(products.named(t.getHeaderRight()));
        shown.setFooterLeft(products.named(t.getFooterLeft()));
        shown.setFooterCenter(products.named(t.getFooterCenter()));
        shown.setFooterRight(products.named(t.getFooterRight()));
        return shown;
    }

    /** Under a signature page: "Signed electronically in the QMS.", or in the DMS when that is what is installed. */
    public String signedNote() { return "Signed electronically in the " + products.shortName() + "."; }

    @Transactional
    public PdfTemplate save(PdfTemplate req) {
        if (req.getModule() == null || req.getModule().isBlank())
            throw AppException.badRequest("module is required");
        String key = req.getModule().trim().toUpperCase();
        if (!AREAS.contains(key)) throw AppException.badRequest("Unknown PDF area: " + key);
        validate(req);
        // Re-use a soft-deleted row: module is unique, so a new insert would fail.
        PdfTemplate row = repo.findFirstByModule(key).orElseGet(PdfTemplate::new);
        row.setModule(key);
        row.setIsDeleted(false);
        copy(req, row);
        return repo.save(row);
    }

    private static void copy(PdfTemplate from, PdfTemplate to) {
        to.setCoverTitle(from.getCoverTitle());
        to.setCoverSubtitle(from.getCoverSubtitle());
        to.setHeaderLine(from.getHeaderLine());
        to.setFooterLine(from.getFooterLine());
        to.setIncludeCover(Boolean.TRUE.equals(from.getIncludeCover()));
        to.setEnabled(from.getEnabled() == null ? Boolean.TRUE : from.getEnabled());
        to.setLogoData(blankToNull(from.getLogoData()));
        to.setLogoPosition(oneOf(from.getLogoPosition(), "HEADER_LEFT", "NONE", "HEADER_LEFT", "HEADER_CENTER", "HEADER_RIGHT"));
        to.setLogoHeight(clamp(from.getLogoHeight(), 28, 12, 48));
        to.setHeaderLeft(from.getHeaderLeft());
        to.setHeaderCenter(from.getHeaderCenter());
        to.setHeaderRight(from.getHeaderRight());
        to.setHeaderRule(from.getHeaderRule() == null || from.getHeaderRule());
        to.setFooterLeft(from.getFooterLeft());
        to.setFooterCenter(from.getFooterCenter());
        to.setFooterRight(from.getFooterRight());
        to.setFooterRule(from.getFooterRule() == null || from.getFooterRule());
        to.setPageNumberPosition(oneOf(from.getPageNumberPosition(), "FOOTER_RIGHT",
                "NONE", "FOOTER_LEFT", "FOOTER_CENTER", "FOOTER_RIGHT", "HEADER_RIGHT"));
        to.setPageNumberFormat(oneOf(from.getPageNumberFormat(), "Page {n} of {total}",
                "Page {n} of {total}", "Page {n}", "{n} / {total}", "{n}"));
        to.setWatermarkType(oneOf(from.getWatermarkType(), "USER_STAMP", "NONE", "TEXT", "LOGO", "USER_STAMP"));
        to.setWatermarkText(from.getWatermarkText());
        to.setWatermarkOpacity(clamp(from.getWatermarkOpacity(), 18, 5, 60));
        to.setWatermarkAngle(from.getWatermarkAngle() != null && from.getWatermarkAngle() == 0 ? 0 : 45);
        to.setAccentColor(from.getAccentColor() == null || from.getAccentColor().isBlank() ? "#1F4E79" : from.getAccentColor());
    }

    private void validate(PdfTemplate t) {
        if (t.getLogoData() != null && !t.getLogoData().isBlank()) decodeLogo(t.getLogoData());   // throws if bad
        if (t.getAccentColor() != null && !t.getAccentColor().isBlank() && !t.getAccentColor().matches("#[0-9A-Fa-f]{6}"))
            throw AppException.badRequest("Line colour must look like #1F4E79.");
        if ("TEXT".equals(t.getWatermarkType()) && (t.getWatermarkText() == null || t.getWatermarkText().isBlank()))
            throw AppException.badRequest("Enter the watermark text, or choose another watermark.");
    }

    // ── Page furniture for every PDF writer ───────────────────────────────

    /**
     * Header / footer / page number / watermark for one PDF, from the area's
     * template. {@code title} and {@code record} fill the {title} and
     * {record} placeholders.
     */
    @Transactional(readOnly = true)
    public PdfTemplateDecorator decorator(String area, String title, String record) {
        return decoratorFor(resolve(area), area, title, record);
    }

    /** Logo in the header of DMS documents. @param picture null for the logo of the PDF templates */
    public record HeaderLogo(byte[] picture, String position, int height) {}

    /** Header and footer for a document of the DMS. */
    @Transactional(readOnly = true)
    public PdfTemplateDecorator documentDecorator(PdfTemplate design, String title, String number, String version, String effective, HeaderLogo logo) {
        PdfTemplate tpl = new PdfTemplate();
        tpl.setModule(DOCUMENTS);
        copy(design, tpl);
        tpl.setLogoPosition(logo.position());
        tpl.setLogoHeight(logo.height());
        Image image = null;
        try {
            image = logo.picture() != null ? Image.getInstance(logo.picture()) : logoOf(sharedLogo());
        } catch (Exception e) { log.warn("Company logo unreadable: {}", e.getMessage()); }
        return decoratorFor(tpl, DOCUMENTS, title, number + " v" + version, image, Map.of("version", version, "effective", effective));
    }

    /** The design of DMS documents: their own, or the shared one. */
    @Transactional(readOnly = true)
    public PdfTemplate documentDesign() {
        return ownDocumentDesign().filter(t -> Boolean.TRUE.equals(t.getEnabled())).orElseGet(this::sharedDocumentDesign);
    }

    /** The own design of DMS documents, also while it is switched off. */
    @Transactional(readOnly = true)
    public Optional<PdfTemplate> ownDocumentDesign() { return repo.findByModuleAndIsDeletedFalse(DOCUMENTS); }

    /** The design for all documents. The stamp of the DMS already says who printed a page and when, so the footer doesn't. */
    @Transactional(readOnly = true)
    public PdfTemplate sharedDocumentDesign() {
        PdfTemplate tpl = new PdfTemplate();
        tpl.setModule(DOCUMENTS);
        copy(resolve("COMMON"), tpl);
        tpl.setFooterLeft(withoutPrinter(tpl.getFooterLeft()));
        tpl.setFooterCenter(withoutPrinter(tpl.getFooterCenter()));
        tpl.setFooterRight(withoutPrinter(tpl.getFooterRight()));
        return tpl;
    }

    private static String withoutPrinter(String text) { return text != null && text.contains("{user}") ? null : text; }

    /** @param design header, footer, page numbers and colour; null goes back to the shared design and keeps the own one for later */
    @Transactional
    public void saveDocumentDesign(PdfTemplate design) {
        Optional<PdfTemplate> own = ownDocumentDesign();
        if (design == null) {
            own.ifPresent(t -> { t.setEnabled(false); repo.save(t); });
            return;
        }
        PdfTemplate t = new PdfTemplate();
        copy(own.orElseGet(() -> resolve("COMMON")), t);
        if (own.isEmpty()) t.setLogoData(null);
        t.setModule(DOCUMENTS);
        t.setEnabled(true);
        t.setHeaderLeft(design.getHeaderLeft()); t.setHeaderCenter(design.getHeaderCenter()); t.setHeaderRight(design.getHeaderRight()); t.setHeaderRule(design.getHeaderRule());
        t.setFooterLeft(design.getFooterLeft()); t.setFooterCenter(design.getFooterCenter()); t.setFooterRight(design.getFooterRight()); t.setFooterRule(design.getFooterRule());
        t.setPageNumberPosition(design.getPageNumberPosition()); t.setPageNumberFormat(design.getPageNumberFormat()); t.setAccentColor(design.getAccentColor());
        save(t);
    }

    /** The logo for all documents as a data address, or null. */
    @Transactional(readOnly = true)
    public String sharedLogo() { return repo.findByModuleAndIsDeletedFalse("COMMON").map(PdfTemplate::getLogoData).filter(d -> !d.isBlank()).orElse(null); }

    /** The company logo as a picture for a PDF, or null. */
    public Image sharedLogoImage() {
        String data = sharedLogo();
        return data == null ? null : logoOf(data);
    }

    public String companyName() { return tenantBranding.companyName(); }

    private PdfTemplateDecorator decoratorFor(PdfTemplate tpl, String area, String title, String record) {
        return decoratorFor(tpl, area, title, record, logoFor(tpl),
                DOCUMENTS.equalsIgnoreCase(area) ? Map.of("version", "1.0", "effective", DATE.format(LocalDateTime.now())) : Map.of());
    }

    private PdfTemplateDecorator decoratorFor(PdfTemplate tpl, String area, String title, String record, Image logo, Map<String, String> more) {
        String user = orgSecurity.currentUser()
                .map(u -> u.getFullName() == null || u.getFullName().isBlank() ? u.getUsername() : u.getFullName())
                .orElse("SYSTEM");
        String viewer = orgSecurity.currentUser().map(u -> u.getUsername()).orElse("SYSTEM");
        Map<String, String> tokens = new HashMap<>();
        tokens.put("company", tenantBranding.companyName());
        tokens.put("title", title == null ? "" : title);
        tokens.put("module", areaLabel(area));
        tokens.put("record", record == null ? "" : record);
        tokens.put("date", DATE.format(LocalDateTime.now()));
        tokens.put("user", user);
        tokens.putAll(more);
        return new PdfTemplateDecorator(tpl, logo, tokens, watermarkEnabled && !DOCUMENTS.equalsIgnoreCase(area), viewer, STAMP.format(LocalDateTime.now()));
    }

    /** The template's logo, else the COMMON template's logo, else none. */
    private Image logoFor(PdfTemplate tpl) {
        return logoOf(tpl.getLogoData() == null || tpl.getLogoData().isBlank() ? sharedLogo() : tpl.getLogoData());
    }

    private static Image logoOf(String data) {
        if (data == null) return null;
        try { return decodeLogo(data); }
        catch (Exception e) { log.warn("PDF logo unreadable: {}", e.getMessage()); return null; }
    }

    private static Image decodeLogo(String dataUrl) {
        String b64 = dataUrl.contains(",") ? dataUrl.substring(dataUrl.indexOf(',') + 1) : dataUrl;
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(b64.trim()); }
        catch (IllegalArgumentException e) { throw AppException.badRequest("The logo file could not be read."); }
        if (bytes.length > MAX_LOGO_BYTES) throw AppException.badRequest("The logo must be smaller than 500 KB.");
        try { return Image.getInstance(bytes); }
        catch (Exception e) { throw AppException.badRequest("The logo must be a PNG or JPEG image."); }
    }

    public static String areaLabel(String area) {
        if (area == null) return "";
        return switch (area.toUpperCase()) {
            case "COMMON" -> "All documents";
            case "CAPA" -> "CAPA";
            case "DEVIATION" -> "Deviation";
            case "INCIDENT" -> "Incident";
            case "MARKET_COMPLAINT" -> "Market complaint";
            case "CHANGE_CONTROL" -> "Change control";
            case DOCUMENTS -> "Documents (DMS)";
            case "REPORTS" -> "Reports";
            case "MANAGEMENT_REVIEW" -> "Management review";
            default -> area;
        };
    }

    // ── Sample PDF (for the editor's "Download sample") ───────────────────

    /** Two-page sample using the given (possibly unsaved) settings. */
    public byte[] sample(PdfTemplate settings) {
        validate(settings);
        String area = settings.getModule() == null ? "COMMON" : settings.getModule().toUpperCase();
        PdfTemplate tpl = new PdfTemplate();
        tpl.setModule(area);
        copy(settings, tpl);
        String title = areaLabel(area) + " — sample";
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new PdfDoc(PageSize.A4, 36, 36, 64, 48);
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            writer.setPageEvent(decoratorFor(tpl, area, title, DOCUMENTS.equals(area) ? "DOC-SOP-0001 v1.0" : "CAPA-2026-0001"));
            doc.open();
            Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, new Color(33, 33, 33));
            Font body = FontFactory.getFont(FontFactory.HELVETICA, 9, new Color(60, 60, 60));
            Font th = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
            if (Boolean.TRUE.equals(tpl.getIncludeCover()) && tpl.getCoverTitle() != null && !tpl.getCoverTitle().isBlank()) {
                Paragraph c = new Paragraph(tpl.getCoverTitle(), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 22));
                c.setAlignment(Element.ALIGN_CENTER); c.setSpacingBefore(160);
                doc.add(c);
                if (tpl.getCoverSubtitle() != null) {
                    Paragraph s = new Paragraph(tpl.getCoverSubtitle(), body);
                    s.setAlignment(Element.ALIGN_CENTER);
                    doc.add(s);
                }
                doc.newPage();
            }
            doc.add(new Paragraph(title, h1));
            doc.add(new Paragraph("This sample shows how the header, footer, page numbers and watermark look. "
                    + "The body of real documents is unchanged.", body));
            doc.add(Chunk.NEWLINE);
            PdfPTable t = new PdfPTable(new float[]{2, 4, 2, 2});
            t.setWidthPercentage(100);
            t.setHeaderRows(1);
            for (String h : List.of("Record", "Title", "Status", "Due")) {
                PdfPCell c = new PdfPCell(new Phrase(h, th));
                c.setBackgroundColor(Color.decode(tpl.getAccentColor()));
                c.setPadding(5);
                t.addCell(c);
            }
            for (int i = 1; i <= 70; i++) {
                for (String v : List.of((DOCUMENTS.equals(area) ? "DOC-SOP-" : "CAPA-2026-") + String.format("%04d", i), "Sample record " + i,
                        i % 3 == 0 ? "Closed" : "Open", DATE.format(LocalDateTime.now().plusDays(i)))) {
                    PdfPCell c = new PdfPCell(new Phrase(v, body));
                    c.setPadding(4);
                    c.setBorderColor(new Color(225, 225, 225));
                    t.addCell(c);
                }
            }
            doc.add(t);
            doc.close();
            return out.toByteArray();
        } catch (AppException e) {
            throw e;
        } catch (Exception e) {
            throw AppException.internalError("Could not build the sample PDF: " + e.getMessage());
        }
    }

    // ── small helpers ─────────────────────────────────────────────────────
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }
    private static int clamp(Integer v, int d, int lo, int hi) { return v == null ? d : Math.max(lo, Math.min(hi, v)); }
    private static String oneOf(String v, String d, String... allowed) {
        if (v == null) return d;
        for (String a : allowed) if (a.equals(v)) return v;
        return d;
    }
}
