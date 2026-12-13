package com.qms.module.reports.repository;

import com.qms.module.reports.entity.ScheduledReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ScheduledReportRepository extends JpaRepository<ScheduledReport, Long> {

    List<ScheduledReport> findAllByIsDeletedFalseOrderByNameAsc();

    @Query("""
        SELECT s FROM ScheduledReport s
        WHERE s.isDeleted = false
          AND s.enabled   = true
          AND s.nextRunAt IS NOT NULL
          AND s.nextRunAt <= :now
    """)
    List<ScheduledReport> findDue(@Param("now") LocalDateTime now);
}
