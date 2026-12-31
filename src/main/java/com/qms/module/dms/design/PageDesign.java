package com.qms.module.dms.design;

import com.qms.common.util.PdfText;
import com.lowagie.text.PageSize;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.*;
import com.qms.common.util.ZoneIds;
import com.qms.common.exception.AppException;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.admin.pdftemplate.service.PdfTemplateDecorator;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import com.qms.module.dms.copy.DmsSettings;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.enums.ApprovalStep;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.repository.DocumentApprovalRepository;
import com.qms.module.dms.type.DocumentType;
import com.qms.module.dms.type.DocumentTypeService;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Puts the PDF template around a document that leaves the system: an approval page in front, and header and footer on
 * its pages. The stored file is never changed. Room is kept at the bottom for the stamp, which is added afterwards.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PageDesign {

    /** Height of the header and of the footer; written documents leave this room themselves. */
    public static final float HEAD = 62, FOOT = 66;
    /** Extra room above the header for a stamp at the top of the page. */
    public static final float TOP_STAMP = 28;
    private static final float SIDE = 36;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm z", Locale.ENGLISH);

    private final PdfTemplateService         templates;
    private final DocumentTypeService        types;
    private final DocumentApprovalRepository approvals;
    private final UserRepository             users;

    private final PdfText text = new PdfText();

    public String signedNote() { return templates.signedNote(); }

    /** @param pages so many pages at the front carry the design */
    public record Designed(byte[] pdf, int pages) {}

    public Designed apply(Document doc, byte[] pdf, DmsSettings.Style stamp) {
        DocumentType type = types.of(doc.getCategory());
        boolean written = Boolean.TRUE.equals(doc.getWritten());
        boolean front = Boolean.TRUE.equals(type.getApprovalPage()), all = written || Boolean.TRUE.equals(type.getPageDesign());
        if (!front && !all) return new Designed(pdf, 0);
        // A file that can't take the design can still be read; stamping it says so if it can't even be marked.
        try { return draw(doc, type, pdf, stamp, front, all, written); } catch (Exception | LinkageError ex) {
            log.warn("PDF design not added to document {} v{}: {}", doc.getDocNumber(), doc.getVersion(), ex.toString());
            return new Designed(pdf, 0);
        }
    }

    private Designed draw(Document doc, DocumentType type, byte[] pdf, DmsSettings.Style stamp, boolean front, boolean all, boolean written) throws Exception {
        PdfTemplate design = templates.documentDesign();
        float above = stamp.position() == DmsSettings.StampPosition.TOP ? TOP_STAMP : 0;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfReader reader = new PdfReader(pdf);
            if (all && !written) shrink(reader, HEAD + above, FOOT);
            Rectangle first = reader.getPageSizeWithRotation(1);
            PdfStamper stamper = new PdfStamper(reader, out);
            int added = 0;
            if (front) {
                boolean upright = first.getWidth() < first.getHeight() && first.getWidth() > 550 && first.getWidth() < 650;
                Rectangle size = upright ? new Rectangle(first.getWidth(), first.getHeight()) : PageSize.A4;
                PdfReader page = new PdfReader(ApprovalPage.draw(content(doc, type), size, accent(design.getAccentColor()), text));
                added = page.getNumberOfPages();
                for (int i = 1; i <= added; i++) {
                    stamper.insertPage(i, size);
                    stamper.getOverContent(i).addTemplate(stamper.getImportedPage(page, i), 0, 0);
                }
            }
            int total = reader.getNumberOfPages(), designed = all ? total : added;
            PdfTemplateDecorator frame = templates.documentDecorator(design, doc.getTitle(), doc.getDocNumber(), doc.getVersion(),
                    doc.getEffectiveDate() == null ? "" : DAY.format(doc.getEffectiveDate()), logo(stamp));
            paint(reader, stamper, frame, designed, all ? total : 0, above);
            stamper.close();
            reader.close();
            return new Designed(out.toByteArray(), designed);
        }
    }

    /** Header and footer on the first page of a sample. */
    public Designed sample(byte[] pdf, PdfTemplate design, DmsSettings.Style stamp, String title, String number) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfReader reader = new PdfReader(pdf);
            PdfStamper stamper = new PdfStamper(reader, out);
            paint(reader, stamper, templates.documentDecorator(design, title, number, "1.0", DAY.format(LocalDate.now()), logo(stamp)),
                    1, reader.getNumberOfPages(), stamp.position() == DmsSettings.StampPosition.TOP ? TOP_STAMP : 0);
            stamper.close();
            reader.close();
            return new Designed(out.toByteArray(), 1);
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            throw AppException.badRequest("The header and footer can't be drawn: " + ex.getMessage());
        }
    }

    /** @param total number of pages, or 0 for no page numbers */
    private static void paint(PdfReader reader, PdfStamper stamper, PdfTemplateDecorator frame, int pages, int total, float above) throws Exception {
        for (int p = 1; p <= pages; p++) {
            Rectangle page = reader.getPageSizeWithRotation(p);
            PdfContentByte over = stamper.getOverContent(p);
            over.saveState();
            float w = page.getWidth(), h = page.getHeight();
            // The stamp has two lines at the bottom left and a QR code at the bottom right.
            frame.paint(new PdfTemplateDecorator.Page(over, w, SIDE, w - SIDE, h - 12 - above, h - HEAD - above, 38, w - 64, p, total));
            over.restoreState();
        }
    }

    private static PdfTemplateService.HeaderLogo logo(DmsSettings.Style style) {
        return new PdfTemplateService.HeaderLogo(style.logoBytes(), style.logoPosition() == DmsSettings.LogoPosition.NONE ? "NONE" : "HEADER_" + style.logoPosition(), style.logoHeight());
    }

    // ─── Making room ──────────────────────────────────────────

    /** Makes the content of every page smaller, with free bands of these heights above and below as the page is seen. */
    static void shrink(PdfReader reader, float head, float foot) throws Exception {
        Set<PdfDictionary> moved = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int p = 1; p <= reader.getNumberOfPages(); p++) {
            PdfDictionary page = reader.getPageN(p);
            Rectangle box = PdfReader.getNormalizedRectangle(new PdfArray(edges(reader.getCropBox(p))));
            float w = box.getWidth(), h = box.getHeight();
            int turn = ((reader.getPageRotation(p) % 360) + 360) % 360;
            float seenW = turn % 180 == 0 ? w : h, seenH = turn % 180 == 0 ? h : w;
            float s = (seenH - head - foot) / seenH;
            if (s <= 0.3f) continue;   // too small to take a header, for example a label
            float side = seenW * (1 - s) / 2;
            // The same shift, in the directions of a page that is shown turned.
            float x = switch (turn) { case 90 -> w * (1 - s) - foot; case 180 -> w * (1 - s) - side; case 270 -> foot; default -> side; };
            float y = switch (turn) { case 90 -> side; case 180 -> h * (1 - s) - foot; case 270 -> h * (1 - s) - side; default -> foot; };
            float dx = x - s * box.getLeft(), dy = y - s * box.getBottom();

            // As one drawing, so that nothing the page leaves behind disturbs what is added later.
            PRStream form = new PRStream(reader, reader.getPageContent(p));
            form.put(PdfName.TYPE, PdfName.XOBJECT);
            form.put(PdfName.SUBTYPE, PdfName.FORM);
            form.put(PdfName.BBOX, new PdfArray(edges(box)));
            PdfObject resources = page.get(PdfName.RESOURCES);
            form.put(PdfName.RESOURCES, resources == null ? new PdfDictionary() : resources);
            if (page.get(PdfName.GROUP) != null) form.put(PdfName.GROUP, page.get(PdfName.GROUP));
            PdfDictionary drawings = new PdfDictionary(), own = new PdfDictionary();
            drawings.put(new PdfName("DmsPage"), reader.addPdfObject(form));
            own.put(PdfName.XOBJECT, drawings);
            page.put(PdfName.RESOURCES, own);
            page.put(PdfName.CONTENTS, reader.addPdfObject(new PRStream(reader,
                    String.format(Locale.ROOT, "q %.5f 0 0 %.5f %.3f %.3f cm /DmsPage Do Q", s, s, dx, dy).getBytes(java.nio.charset.StandardCharsets.US_ASCII))));
            PdfArray sheet = new PdfArray(new float[]{0, 0, w, h});
            page.put(PdfName.MEDIABOX, sheet);
            for (PdfName other : List.of(PdfName.CROPBOX, PdfName.TRIMBOX, PdfName.BLEEDBOX, PdfName.ARTBOX)) page.remove(other);

            // Links, form fields and comments lie on top of the content and move with it.
            if (PdfReader.getPdfObject(page.get(PdfName.ANNOTS)) instanceof PdfArray notes) {
                for (int i = 0; i < notes.size(); i++) {
                    if (PdfReader.getPdfObject(notes.getPdfObject(i)) instanceof PdfDictionary note && moved.add(note)) {
                        move(note, PdfName.RECT, s, dx, dy);
                        move(note, PdfName.QUADPOINTS, s, dx, dy);
                    }
                }
            }
        }
    }

    private static float[] edges(Rectangle r) { return new float[]{r.getLeft(), r.getBottom(), r.getRight(), r.getTop()}; }

    private static void move(PdfDictionary note, PdfName key, float s, float dx, float dy) {
        if (!(PdfReader.getPdfObject(note.get(key)) instanceof PdfArray points)) return;
        float[] to = new float[points.size()];
        for (int i = 0; i < to.length; i++) {
            if (!(PdfReader.getPdfObject(points.getPdfObject(i)) instanceof PdfNumber n)) return;
            to[i] = n.floatValue() * s + (i % 2 == 0 ? dx : dy);
        }
        note.put(key, new PdfArray(to));
    }

    // ─── What the approval page says ──────────────────────────

    static Color accent(String c) {
        try { return Color.decode(c == null || c.isBlank() ? "#1F4E79" : c); } catch (NumberFormatException ex) { return new Color(31, 78, 121); }
    }

    private ApprovalPage.Content content(Document doc, DocumentType type) {
        List<String[]> facts = new ArrayList<>();
        fact(facts, "Document number", doc.getDocNumber());
        fact(facts, "Version", doc.getVersion());
        fact(facts, "Department", doc.getDepartment());
        fact(facts, "Site", doc.getSite());
        fact(facts, "Owner", name(doc.getOwnerName()));
        fact(facts, "Effective date", doc.getEffectiveDate() == null ? "Not set yet" : (doc.isEffective() || doc.isTerminal() || doc.isScheduled() ? "" : "Planned: ") + day(doc.getEffectiveDate()));
        fact(facts, "Next review", day(doc.getReviewDate()));
        fact(facts, Boolean.TRUE.equals(doc.getTemporary()) ? "Temporary, valid until" : "Expiry date", day(doc.getExpiryDate()));
        if (doc.getParentId() != null) fact(facts, "What changed", shorten(doc.getChangeSummary()));

        List<ApprovalPage.Signature> signed = signatures(doc);
        boolean any = signed.stream().anyMatch(s -> s.when() != null);
        return new ApprovalPage.Content(templates.companyName(), type.getName(), doc.getTitle(), facts, null, signed,
                any ? signedNote() : null);
    }

    List<ApprovalPage.Signature> signatures(Document doc) {
        List<ApprovalPage.Signature> out = new ArrayList<>();
        boolean sent = doc.getSubmittedAt() != null;
        out.add(new ApprovalPage.Signature("Written by", name(doc.getAuthorName()), sent ? time(doc.getSubmittedAt()) : null));
        if (sent && doc.getSubmittedByName() != null && !doc.getSubmittedByName().equals(doc.getAuthorName())) {
            out.set(0, new ApprovalPage.Signature("Written by", name(doc.getAuthorName()), time(doc.getCreatedAt())));
            out.add(new ApprovalPage.Signature("Sent for review by", name(doc.getSubmittedByName()), time(doc.getSubmittedAt())));
        }
        if (doc.getEmergencyByName() != null) {
            out.add(new ApprovalPage.Signature("Emergency release by", name(doc.getEmergencyByName()), time(doc.getPublishedAt())));
        }
        List<DocumentApproval> rows = new ArrayList<>(doc.getId() == null ? List.of() : approvals.findByDocument_IdOrderByCreatedAtAsc(doc.getId()));
        rows.sort(java.util.Comparator.comparing(a -> a.getSequenceNo() == null ? 0 : a.getSequenceNo()));
        int round = rows.stream().mapToInt(a -> a.getReviewCycle() == null ? 1 : a.getReviewCycle()).max().orElse(1);
        boolean approved = false;
        for (ApprovalStep step : List.of(ApprovalStep.REVIEW, ApprovalStep.APPROVAL)) {
            for (DocumentApproval a : rows) {
                if (a.getStep() != step || (a.getReviewCycle() != null && a.getReviewCycle() != round)) continue;
                if (a.getDecision() != DocumentStatus.APPROVED && a.getDecision() != DocumentStatus.UNDER_REVIEW) continue;
                boolean done = a.getDecision() == DocumentStatus.APPROVED;
                approved |= step == ApprovalStep.APPROVAL;
                out.add(new ApprovalPage.Signature(step == ApprovalStep.REVIEW ? "Reviewed by" : "Approved by",
                        a.getDecidedByName() == null ? name(a.getApproverName()) : name(a.getDecidedByName()) + ", for " + name(a.getApproverName()),
                        done ? time(a.getDecidedAt()) : null));
            }
        }
        if (!approved) {
            out.add(doc.getApprovedAt() != null ? new ApprovalPage.Signature("Approved by", name(doc.getApprovedByName()), time(doc.getApprovedAt()))
                    : new ApprovalPage.Signature("Approved by", "—", null));
        }
        return out;
    }

    /** Documents keep sign-in names in some places; people read full names. */
    private String name(String username) {
        if (username == null || username.isBlank()) return "—";
        return users.findByUsernameAndIsDeletedFalse(username).map(com.qms.module.dms.access.DmsPeople::nameOf).orElse(username);
    }

    private static void fact(List<String[]> to, String label, String value) {
        if (value != null && !value.isBlank()) to.add(new String[]{label, value});
    }

    private static String shorten(String s) { return s == null || s.length() <= 600 ? s : s.substring(0, 600).stripTrailing() + "…"; }

    private static String day(LocalDate d) { return d == null ? null : DAY.format(d); }

    /** Stored in the time of the server, shown in the time of the site. */
    private static String time(LocalDateTime t) {
        return t == null ? null : TIME.format(t.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneIds.app()));
    }
}
