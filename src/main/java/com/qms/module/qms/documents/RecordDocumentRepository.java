package com.qms.module.qms.documents;

import com.qms.common.enums.QmsRecordType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RecordDocumentRepository extends JpaRepository<RecordDocument, Long> {
    List<RecordDocument> findByRecordTypeAndRecordIdAndEndedAtIsNullOrderByIdAsc(QmsRecordType type, Long recordId);
    List<RecordDocument> findByDocNumberAndEndedAtIsNullOrderByIdDesc(String docNumber);
}
