package com.qms.module.reports.repository;

import com.qms.module.reports.entity.ScheduledReportRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ScheduledReportRunRepository extends JpaRepository<ScheduledReportRun, Long> {
    List<ScheduledReportRun> findTop50ByScheduledReportIdAndIsDeletedFalseOrderByStartedAtDesc(Long reportId);
}
