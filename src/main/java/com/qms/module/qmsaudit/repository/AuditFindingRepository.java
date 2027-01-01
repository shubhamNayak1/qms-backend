package com.qms.module.qmsaudit.repository;

import com.qms.module.qmsaudit.entity.AuditFinding;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditFindingRepository extends JpaRepository<AuditFinding, Long> {

    List<AuditFinding> findAllByAuditIdOrderByFindingNo(Long auditId);

    long countByAuditId(Long auditId);

    long countByAuditIdAndStatusNot(Long auditId, AuditFinding.Status status);

    List<AuditFinding> findAllByStatusAndDueDateLessThanEqual(AuditFinding.Status status, java.time.LocalDate until);
}
