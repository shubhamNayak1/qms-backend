package com.qms.module.qms.common.repository;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.entity.QmsTcdExtensionHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface QmsTcdExtensionHistoryRepository
        extends JpaRepository<QmsTcdExtensionHistory, Long> {

    /** Newest first — drives the Extension History accordion. */
    List<QmsTcdExtensionHistory>
        findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByRequestedAtDesc(
            QmsRecordType recordType, Long recordId);
}
