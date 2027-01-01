package com.qms.module.qms.common.export;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.pdf.PdfPTable;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.util.CodeWords;
import com.qms.module.qms.changecontrol.export.ChangeControlPdfReportService;
import com.qms.module.qms.common.entity.QmsEsignature;
import com.qms.module.qms.common.repository.QmsEsignatureRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.qms.module.qms.common.export.QmsPdfReportSupport.*;

/** The electronic signatures of a record as 21 CFR 11.50 asks for them: printed name, date and time, and meaning. */
@Component
@RequiredArgsConstructor
public class SignatureTable {

    private final QmsEsignatureRepository signatures;

    public void render(Document doc, QmsRecordType type, Long recordId) throws DocumentException {
        List<QmsEsignature> list = type == null || recordId == null ? List.of()
                : new ArrayList<>(signatures.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderBySignedAtDesc(type.name(), recordId));
        if (list.isEmpty()) return;
        Collections.reverse(list);
        sectionBanner(doc, "Electronic Signatures (" + list.size() + ")");
        PdfPTable t = new PdfPTable(new float[]{1.9f, 1.2f, 1.8f, 1.4f, 2.2f});
        t.setWidthPercentage(100);
        for (String h : List.of("Signed by", "Meaning", "Step", "Date and time", "Comment")) addHeader(t, h);
        for (QmsEsignature s : list) {
            String full = s.getUserFullName();
            addBody(t, full == null || full.isBlank() || full.equals(s.getUserName()) ? s.getUserName() : full + " (" + s.getUserName() + ")");
            addBody(t, CodeWords.of(s.getMeaning()));
            addBody(t, step(s));
            addBody(t, s.getSignedAt() == null ? "—" : DT_FMT.format(s.getSignedAt()));
            addBody(t, s.getReason());
        }
        doc.add(t);
    }

    private static String step(QmsEsignature s) {
        try {
            return "Moved to: " + ChangeControlPdfReportService.humanStatus(QmsStatus.valueOf(s.getTargetStatus()));
        } catch (IllegalArgumentException | NullPointerException notAStatus) {
            return CodeWords.of(s.getAction());
        }
    }
}
