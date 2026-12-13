package com.qms.module.audit.repository;

import com.qms.module.audit.entity.RecordChangeLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface RecordChangeLogRepository extends JpaRepository<RecordChangeLog, Long> {

    List<RecordChangeLog> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByChangedAtDesc(
            String recordType, Long recordId);

    Page<RecordChangeLog> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByChangedAtDesc(
            String recordType, Long recordId, Pageable pageable);

    Page<RecordChangeLog> findAllByChangedByIdAndIsDeletedFalseOrderByChangedAtDesc(
            Long changedById, Pageable pageable);

    List<RecordChangeLog> findAllByChangedAtBetweenAndIsDeletedFalseOrderByChangedAtDesc(
            LocalDateTime from, LocalDateTime to);
}
