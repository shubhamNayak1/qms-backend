package com.qms.module.qms.transfer.repository;

import com.qms.module.qms.transfer.entity.RecordTransferLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RecordTransferLineRepository extends JpaRepository<RecordTransferLine, Long> {

    List<RecordTransferLine> findAllByTransferIdAndIsDeletedFalseOrderByMovedAtAsc(Long transferId);

    List<RecordTransferLine> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByMovedAtDesc(
            String recordType, Long recordId);

    boolean existsByRecordTypeAndRecordIdAndNewAssigneeIdAndIsDeletedFalse(String recordType, Long recordId, Long newAssigneeId);
}
