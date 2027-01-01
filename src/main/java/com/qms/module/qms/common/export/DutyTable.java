package com.qms.module.qms.common.export;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.pdf.PdfPTable;
import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.duty.RecordDuties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import static com.qms.module.qms.common.export.QmsPdfReportSupport.*;

/** Notices, reports and the end of a temporary change in the PDF of a record. */
@Component
@RequiredArgsConstructor
public class DutyTable {

    private final RecordDuties duties;

    public void render(Document doc, QmsRecordType type, Long id) throws DocumentException {
        if (type == null || id == null) return;
        var lines = duties.lines(type, id);
        if (lines.isEmpty()) return;
        sectionBanner(doc, "Notices and Decisions");
        PdfPTable t = twoColTable();
        lines.forEach(l -> addKv(t, l.label(), l.text()));
        doc.add(t);
    }
}
