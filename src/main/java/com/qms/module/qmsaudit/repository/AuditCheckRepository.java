package com.qms.module.qmsaudit.repository;

import com.qms.module.qmsaudit.entity.AuditCheck;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditCheckRepository extends JpaRepository<AuditCheck, Long> {

    List<AuditCheck> findAllByAuditIdOrderById(Long auditId);

    long countByAuditIdAndRemovedAtIsNullAndAnswerIsNull(Long auditId);
}
