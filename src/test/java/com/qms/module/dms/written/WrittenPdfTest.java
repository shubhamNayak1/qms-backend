package com.qms.module.dms.written;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.qms.common.exception.AppException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

/** Text from the editor becomes a PDF. */
class WrittenPdfTest {

    static final String PIXEL = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    @Test
    void keepsWhatTheEditorMakesAndDropsTheRest() {
        String html = "<p class=\"ql-align-center\">A  <strong>b</strong></p><ol><li data-list=\"bullet\" class=\"ql-indent-1\">x</li></ol><table><tbody><tr><td data-row=\"1\">c</td></tr></tbody></table><p><img src=\"" + PIXEL + "\" onerror=\"x()\"></p>";
        assertThat(WrittenHtml.clean(html)).contains("A  <strong>", "data-list=\"bullet\"", "ql-indent-1", "<td data-row", PIXEL).doesNotContain("onerror");
        assertThat(WrittenHtml.clean("<script>x</script><a href=\"javascript:x()\">y</a>")).doesNotContain("script");
        assertThat(WrittenHtml.clean("<p><br></p>")).isEmpty();
        assertThatThrownBy(() -> WrittenHtml.clean("<img src=\"data:image/png;base64,AAAA\">")).isInstanceOf(AppException.class);
    }

    @Test
    void sectionsAreNumberedAndNothingIsLost() throws Exception {
        byte[] pdf = WrittenPdf.make("T", List.of(new Section("Purpose", "<p>Keep it between 2 °C and 8 °C.</p>"),
                new Section("Procedure", "<h2>Start</h2><ol><li data-list=\"ordered\">first</li><li data-list=\"ordered\" class=\"ql-indent-1\">inner</li><li data-list=\"ordered\">second</li></ol>"
                        + "<table><tbody><tr><td>left</td><td>right</td></tr></tbody></table><p>before<img src=\"" + PIXEL + "\">after</p>")));
        String text = new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
        assertThat(text).contains("1. Purpose", "2. Procedure", "Start", "first", "a.", "inner", "2.", "second", "left", "right", "before", "after", "°C");
    }

    @Test
    void signsWithoutAFontAreRefusedInsteadOfLeftOut() {
        assertThatCode(() -> WrittenPdf.make("T", List.of(new Section("S", "<p>pH ≥ 6,5 → α ≤ 5 µm, H₂O ✔ ☐ “ok” – € नमस्ते ₹</p>")))).doesNotThrowAnyException();
        assertThatThrownBy(() -> WrittenPdf.make("T", List.of(new Section("S", "<p>你好</p>")))).hasMessageContaining("can't be shown");
    }

    @Test
    void plainTextHasOneLinePerParagraph() {
        assertThat(WrittenHtml.plain(List.of(new Section("Scope", "<p>One <em>two</em></p><ol><li>three</li></ol><table><tbody><tr><td>a</td><td>b</td></tr></tbody></table>"))))
                .isEqualTo("1. Scope\nOne two\n- three\na | b");
    }

    @Test
    void listNumbers() {
        assertThat(WrittenPdf.number(28, 1)).isEqualTo("ab.");
        assertThat(WrittenPdf.number(4, 2)).isEqualTo("iv.");
    }

    @Test
    void theAuditTrailSaysWhichSectionsChanged() {
        assertThat(WrittenService.changes(List.of(new Section("A", "1"), new Section("B", "1")), List.of(new Section("A", "2"), new Section("C", "1"))))
                .isEqualTo("Text changed in: A; sections added: C; sections taken out: B");
    }
}
