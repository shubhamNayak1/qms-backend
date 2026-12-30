package com.qms.module.dms.design;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.admin.pdftemplate.service.PdfTemplateDecorator;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import com.qms.module.dms.copy.DmsSettings;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.enums.*;
import com.qms.module.dms.repository.DocumentApprovalRepository;
import com.qms.module.dms.type.*;
import com.qms.module.user.repository.UserRepository;
import org.junit.jupiter.api.*;

import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.*;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Approval page, header and footer around a document. */
class PageDesignTest {

    private final PdfTemplateService templates = mock(PdfTemplateService.class);
    private final DocumentTypeService types = mock(DocumentTypeService.class);
    private final DocumentApprovalRepository approvals = mock(DocumentApprovalRepository.class);
    private final PageDesign design = new PageDesign(templates, types, approvals, mock(UserRepository.class));
    private final DocumentType type = DocumentType.builder().code("SOP").name("Procedure").build();
    private final DmsSettings.Style style = new DmsSettings().look().style();
    private final Document doc = Document.builder().docNumber("SOP-1").version("1.0").title("Cleaning").category("SOP").authorName("writer").build();

    @BeforeEach
    void setUp() {
        when(types.of(any())).thenReturn(type);
        when(templates.companyName()).thenReturn("Company");
        PdfTemplate t = PdfTemplate.builder().module("DOCUMENTS").headerLeft("{company}").headerRight("{record}").footerLeft("FOOT").build();
        when(templates.documentDesign()).thenReturn(t);
        when(templates.documentDecorator(any(), any(), any(), any(), any(), any())).thenAnswer(i -> new PdfTemplateDecorator(t, null,
                Map.of("company", "HEAD", "record", i.getArgument(2) + " v" + i.getArgument(3)), false, "me", "now"));
    }

    @Test
    void theApprovalPageComesFirstAndTheFileStaysAsItIs() throws Exception {
        PageDesign.Designed d = design.apply(doc, pdf(2, 0), style);
        PdfReader r = new PdfReader(d.pdf());
        assertThat(r.getNumberOfPages()).isEqualTo(3);
        assertThat(d.pages()).isEqualTo(1);
        assertThat(words(r, 1)).contains("SOP-1", "Cleaning", "Not signed yet", "HEAD", "FOOT").doesNotContain("Page 1");
        assertThat(words(r, 2)).contains("body 1").doesNotContain("HEAD");
    }

    @Test
    void withHeaderAndFooterAllPagesAreNumbered() throws Exception {
        type.setPageDesign(true);
        PageDesign.Designed d = design.apply(doc, pdf(2, 0), style);
        PdfReader r = new PdfReader(d.pdf());
        assertThat(d.pages()).isEqualTo(3);
        assertThat(words(r, 1)).contains("Page 1 of 3");
        assertThat(words(r, 3)).contains("HEAD", "Page 3 of 3");
    }

    @Test
    void nothingHappensWhenBothAreOff() throws Exception {
        type.setApprovalPage(false);
        byte[] file = pdf(1, 0);
        assertThat(design.apply(doc, file, style).pdf()).isSameAs(file);
        doc.setWritten(true);
        assertThat(design.apply(doc, file, style).pages()).isEqualTo(1);
    }

    /** The free band is above and below as the page is seen, however it is turned, and links move along. */
    @Test
    void turnedPagesGetTheirRoomOnTheRightSide() throws Exception {
        for (int turn : new int[]{0, 90, 180, 270}) {
            PdfReader r = new PdfReader(pdf(1, turn));
            float w = r.getPageSize(1).getWidth(), h = r.getPageSize(1).getHeight();
            float[] link = rect(r);
            PageDesign.shrink(r, 60, 70);
            float[] n = Arrays.stream(new String(r.getPageContent(1)).split(" ")).skip(1).limit(6).map(Float::valueOf).collect(() -> new float[7], (a, v) -> a[(int) a[6]++] = v, (a, b) -> { });
            // The corners of the page after the change, as they are seen.
            float[] a = seen(n[4], n[5], w, h, turn), b = seen(n[4] + n[0] * w, n[5] + n[3] * h, w, h, turn);
            float seenH = turn % 180 == 0 ? h : w, seenW = turn % 180 == 0 ? w : h;
            assertThat(Math.min(a[1], b[1])).as("below, turned " + turn).isCloseTo(70, within(0.1f));
            assertThat(seenH - Math.max(a[1], b[1])).as("above, turned " + turn).isCloseTo(60, within(0.1f));
            assertThat(Math.min(a[0], b[0])).as("in the middle, turned " + turn).isCloseTo(seenW - Math.max(a[0], b[0]), within(0.1f));
            float[] now = rect(r);
            assertThat(now[0]).isCloseTo(link[0] * n[0] + n[4], within(0.1f));
            assertThat(now[3]).isCloseTo(link[3] * n[3] + n[5], within(0.1f));
        }
    }

    private static float[] rect(PdfReader r) {
        PdfArray a = ((PdfDictionary) PdfReader.getPdfObject(r.getPageN(1).getAsArray(PdfName.ANNOTS).getPdfObject(0))).getAsArray(PdfName.RECT);
        return new float[]{a.getAsNumber(0).floatValue(), a.getAsNumber(1).floatValue(), a.getAsNumber(2).floatValue(), a.getAsNumber(3).floatValue()};
    }

    private static float[] seen(float x, float y, float w, float h, int turn) {
        return switch (turn) { case 90 -> new float[]{y, w - x}; case 180 -> new float[]{w - x, h - y}; case 270 -> new float[]{h - y, x}; default -> new float[]{x, y}; };
    }

    @Test
    void theNewestRoundOfSignaturesIsShown() {
        doc.setId(5L);
        doc.setSubmittedAt(LocalDateTime.of(2026, 1, 2, 10, 0));
        doc.setSubmittedByName("writer");
        when(approvals.findByDocument_IdOrderByCreatedAtAsc(5L)).thenReturn(List.of(
                row("old", ApprovalStep.APPROVAL, DocumentStatus.REJECTED, 1), row("ann", ApprovalStep.APPROVAL, DocumentStatus.UNDER_REVIEW, 2),
                row("rob", ApprovalStep.REVIEW, DocumentStatus.APPROVED, 2)));
        assertThat(design.signatures(doc)).extracting(s -> s.meaning() + " " + s.name() + " " + (s.when() != null))
                .containsExactly("Written by writer true", "Reviewed by rob true", "Approved by ann false");
    }

    private static DocumentApproval row(String who, ApprovalStep step, DocumentStatus decision, int round) {
        return DocumentApproval.builder().approverName(who).step(step).decision(decision).reviewCycle(round).decidedAt(decision == DocumentStatus.UNDER_REVIEW ? null : LocalDateTime.now()).build();
    }

    private static String words(PdfReader r, int page) throws Exception { return new PdfTextExtractor(r).getTextFromPage(page); }

    private static byte[] pdf(int pages, int turn) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        com.lowagie.text.Document d = new com.lowagie.text.Document(new Rectangle(595, 842, turn));
        PdfWriter w = PdfWriter.getInstance(d, out);
        d.open();
        for (int i = 1; i <= pages; i++) {
            d.add(new Paragraph("body " + i));
            w.addAnnotation(PdfAnnotation.createLink(w, new Rectangle(100, 200, 180, 220), PdfAnnotation.HIGHLIGHT_NONE, new PdfAction("https://example.org")));
            d.newPage();
        }
        d.close();
        return out.toByteArray();
    }
}
