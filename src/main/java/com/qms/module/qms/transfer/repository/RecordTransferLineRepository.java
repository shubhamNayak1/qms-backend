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

    interface Worker {
        String getRecordType();
        Long getRecordId();
        Long getUserId();
    }

    /** People who did something to a record while it was theirs, before it was transferred away. Being named on it by mistake does not count. */
    @org.springframework.data.jpa.repository.Query(nativeQuery = true, value = WORKED_ON)
    List<Worker> allWorkedOnBefore();

    @org.springframework.data.jpa.repository.Query(nativeQuery = true, value = WORKED_ON + " AND l.record_type = ?1 AND l.record_id = ?2")
    List<Worker> workersOf(String recordType, Long recordId);

    default java.util.Set<Long> workedOnBefore(String recordType, Long recordId) {
        return workersOf(recordType, recordId).stream().map(Worker::getUserId).collect(java.util.stream.Collectors.toSet());
    }

    String WORKED_ON = """
            SELECT DISTINCT l.record_type AS "recordType", l.record_id AS "recordId", l.previous_assignee_id AS "userId"
              FROM qms_record_transfer_line l JOIN audit_logs a ON a.entity_id = l.record_id AND a.user_id = l.previous_assignee_id AND a.outcome = 'SUCCESS'
               AND a.entity_type = CASE l.record_type WHEN 'CAPA' THEN 'Capa' WHEN 'DEVIATION' THEN 'Deviation' WHEN 'INCIDENT' THEN 'Incident'
                                                      WHEN 'CHANGE_CONTROL' THEN 'ChangeControl' ELSE 'MarketComplaint' END
               AND a.action NOT IN ('DOWNLOAD', 'EXPORT', 'READ') AND a.event_timestamp < l.moved_at
               AND a.event_timestamp >= COALESCE((SELECT MAX(p.moved_at) FROM qms_record_transfer_line p
                                                   WHERE p.record_type = l.record_type AND p.record_id = l.record_id AND p.moved_at < l.moved_at), '-infinity')
             WHERE NOT l.is_deleted""";
}
