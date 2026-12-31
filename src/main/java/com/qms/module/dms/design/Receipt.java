package com.qms.module.dms.design;

import com.qms.common.util.PdfText;
import com.lowagie.text.PageSize;
import com.qms.common.exception.AppException;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** One-page papers about a copy: receipts to sign, and the certificate behind a certified true copy. */
@Component
@RequiredArgsConstructor
public class Receipt {

    /** @param when empty for a line that is signed by hand */
    public record Line(String meaning, String name, String when) {}

    private final PdfTemplateService templates;
    private final UserRepository     users;
    private final PdfText text = new PdfText();

    /** Steps keep sign-in names; people read full names. */
    public String name(String username) {
        return users.findByUsernameAndIsDeletedFalse(username).map(DmsPeople::nameOf).orElse(username);
    }

    public byte[] draw(String kind, String title, List<String[]> facts, String statement, List<Line> lines, String note) {
        try {
            return ApprovalPage.draw(new ApprovalPage.Content(templates.companyName(), kind, title, facts, statement,
                            lines.stream().map(l -> new ApprovalPage.Signature(l.meaning(), l.name(), l.when())).toList(), note),
                    PageSize.A4, PageDesign.accent(templates.documentDesign().getAccentColor()), text);
        } catch (Exception ex) {
            throw AppException.internalError("The paper could not be made: " + ex.getMessage());
        }
    }
}
