package com.qms.module.security.retention.repository;

import com.qms.module.security.retention.entity.RetentionActionLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RetentionActionLogRepository extends JpaRepository<RetentionActionLog, Long> {
    List<RetentionActionLog> findTop200ByOrderByExecutedAtDesc();
    List<RetentionActionLog> findAllByRecordTypeAndRecordIdOrderByExecutedAtDesc(String recordType, Long recordId);
}
