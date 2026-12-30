package com.qms.module.dms.design;

import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.dms.copy.DmsSettings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** How the pages of documents look: what is drawn on them, and their header and footer. */
public final class PageLook {
    private PageLook() {}

    /** Header, footer and page numbers. With own = false, DMS uses the ones that the PDF templates have for all documents. */
    public record Frame(boolean own,
                        @Size(max = 200, message = "A header text can have up to 200 characters") String headerLeft,
                        @Size(max = 200, message = "A header text can have up to 200 characters") String headerCenter,
                        @Size(max = 200, message = "A header text can have up to 200 characters") String headerRight, boolean headerRule,
                        @Size(max = 200, message = "A footer text can have up to 200 characters") String footerLeft,
                        @Size(max = 200, message = "A footer text can have up to 200 characters") String footerCenter,
                        @Size(max = 200, message = "A footer text can have up to 200 characters") String footerRight, boolean footerRule,
                        String pageNumberPosition, String pageNumberFormat,
                        @Pattern(regexp = "#[0-9A-Fa-f]{6}", message = "The line colour must look like #1F4E79") String accentColor) {

        static Frame of(PdfTemplate t, boolean own) {
            return new Frame(own, t.getHeaderLeft(), t.getHeaderCenter(), t.getHeaderRight(), Boolean.TRUE.equals(t.getHeaderRule()),
                    t.getFooterLeft(), t.getFooterCenter(), t.getFooterRight(), Boolean.TRUE.equals(t.getFooterRule()),
                    t.getPageNumberPosition(), t.getPageNumberFormat(), t.getAccentColor());
        }

        PdfTemplate template() {
            PdfTemplate t = new PdfTemplate();
            t.setHeaderLeft(headerLeft); t.setHeaderCenter(headerCenter); t.setHeaderRight(headerRight); t.setHeaderRule(headerRule);
            t.setFooterLeft(footerLeft); t.setFooterCenter(footerCenter); t.setFooterRight(footerRight); t.setFooterRule(footerRule);
            t.setPageNumberPosition(pageNumberPosition); t.setPageNumberFormat(pageNumberFormat); t.setAccentColor(accentColor);
            return t;
        }

        /** For the audit trail. */
        @Override public String toString() {
            return !own ? "from the PDF templates" : "header “" + text(headerLeft) + " | " + text(headerCenter) + " | " + text(headerRight) + "”" + (headerRule ? " with line" : "")
                    + ", footer “" + text(footerLeft) + " | " + text(footerCenter) + " | " + text(footerRight) + "”" + (footerRule ? " with line" : "")
                    + ", page numbers " + pageNumberPosition + " " + pageNumberFormat + ", colour " + accentColor;
        }

        private static String text(String s) { return s == null ? "" : s; }
    }

    /** @param frame null leaves header and footer as they are */
    public record Change(@NotNull(message = "Send the settings of the pages") @Valid DmsSettings.Look look, @Valid Frame frame) {}

    /**
     * What the admin screen shows.
     *
     * @param shared         header and footer that DMS uses while it has no own ones
     * @param sharedLogo     logo of the PDF templates, for the header while there is no company logo
     * @param mayChangeFrame header and footer belong to the PDF designs, which not everyone may change
     */
    public record Screen(DmsSettings.Look look, Frame frame, Frame shared, String sharedLogo, boolean mayChangeFrame) {}
}
