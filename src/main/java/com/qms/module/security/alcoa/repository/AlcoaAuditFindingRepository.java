package com.qms.module.security.alcoa.repository;

import com.qms.module.security.alcoa.entity.AlcoaAuditFinding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AlcoaAuditFindingRepository extends JpaRepository<AlcoaAuditFinding, Long> {
    List<AlcoaAuditFinding> findAllByRunIdAndIsDeletedFalseOrderBySeverityAscPrincipleAsc(Long runId);
}
