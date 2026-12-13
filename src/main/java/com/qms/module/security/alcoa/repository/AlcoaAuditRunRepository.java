package com.qms.module.security.alcoa.repository;

import com.qms.module.security.alcoa.entity.AlcoaAuditRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AlcoaAuditRunRepository extends JpaRepository<AlcoaAuditRun, Long> {
    Optional<AlcoaAuditRun> findByIdAndIsDeletedFalse(Long id);
    List<AlcoaAuditRun>     findTop50ByIsDeletedFalseOrderByStartedAtDesc();
}
