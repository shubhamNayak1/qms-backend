package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** For data kept beside a QMS record: only those who may open the record may read it. */
@Component("qmsRecordGate")
@RequiredArgsConstructor
public class QmsRecordGate {

    private final QmsAccess access;
    private final QmsRecordLookupService records;
    private final com.qms.module.qms.common.repository.QmsCapaAssessmentRepository assessments;

    /** True when the person may open this record; kinds without a record of their own need any view permission. */
    public boolean mayOpen(String recordType, Long recordId) {
        QmsRecordType type = QmsAccess.typeOf(recordType);
        if (type == null) return access.seesAny();
        access.requireView(records.findByTypeAndId(type, recordId));
        return true;
    }

    /** An effectiveness check belongs to its CAPA. */
    public boolean mayOpenAssessment(Long assessmentId) {
        Long capaId = assessments.findById(assessmentId)
                .orElseThrow(() -> com.qms.common.exception.AppException.notFound("Effectiveness check", assessmentId)).getCapaId();
        return mayOpen("CAPA", capaId);
    }
}
