package com.qms.module.qms.common.export;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.pdf.PdfPTable;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.util.CodeWords;
import com.qms.common.util.FactsPdf;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.common.entity.QmsCapaAssessment;
import com.qms.module.qms.common.repository.QmsCapaAssessmentRepository;
import com.qms.module.qms.common.service.QmsCapaAssessmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import static com.qms.module.qms.common.export.QmsPdfReportSupport.*;

/** The effectiveness checks of a CAPA and its follow-up CAPA in the PDF of the record. */
@Component
@RequiredArgsConstructor
public class EffectivenessTable {

    private final QmsCapaAssessmentRepository checks;
    private final QmsCapaAssessmentService    service;

    public void render(Document doc, QmsRecordType type, Long id) throws DocumentException {
        if (type != QmsRecordType.CAPA || id == null) return;
        var rows = checks.findAllByCapaIdAndIsDeletedFalseOrderBySequenceNoAsc(id);
        if (rows.isEmpty()) return;
        sectionBanner(doc, "Effectiveness Checks");
        PdfPTable t = twoColTable();
        for (QmsCapaAssessment r : rows) {
            StringBuilder s = new StringBuilder(CodeWords.of(r.getStatus()));
            if (r.getIsEffective() != null) s.append(r.getIsEffective() ? ". Effective" : ". Not effective");
            if (r.getActionObserved() != null) s.append(": ").append(r.getActionObserved());
            if (r.getCompletedByName() != null) s.append("\n").append(r.getCompletedByName()).append(", ").append(FactsPdf.text(r.getCompletedAt()));
            if (r.getReviewedByName() != null) s.append("\nQA review: ").append(r.getReviewComment()).append(" (").append(r.getReviewedByName()).append(", ").append(FactsPdf.text(r.getReviewedAt())).append(")");
            addKv(t, "Check " + r.getSequenceNo() + ", due " + FactsPdf.text(r.getDueDate()), s.toString());
        }
        Capa next = service.foundNotEffective(id) ? service.followUp(id) : null;
        if (next != null) addKv(t, "Follow-up CAPA", next.getRecordNumber());
        doc.add(t);
    }
}
