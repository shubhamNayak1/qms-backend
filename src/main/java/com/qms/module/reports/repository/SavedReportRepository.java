package com.qms.module.reports.repository;

import com.qms.module.reports.entity.SavedReport;
import com.qms.module.reports.enums.ReportModule;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SavedReportRepository extends JpaRepository<SavedReport, Long> {

    Page<SavedReport> findByModuleInAndIsDeletedFalseOrderByCreatedAtDesc(java.util.Collection<ReportModule> modules, Pageable pageable);

    Page<SavedReport> findByCreatedByUserIdAndModuleInAndIsDeletedFalseOrderByCreatedAtDesc(
            Long userId, java.util.Collection<ReportModule> modules, Pageable pageable);

    Page<SavedReport> findByModuleAndIsDeletedFalseOrderByCreatedAtDesc(
            ReportModule module, Pageable pageable);

    java.util.List<SavedReport> findByNextRunAtLessThanEqualAndIsDeletedFalse(java.time.LocalDateTime now);
}
