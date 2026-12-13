package com.qms.module.reports.subscription.repository;

import com.qms.module.reports.subscription.entity.ReportSubscriptionRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReportSubscriptionRunRepository extends JpaRepository<ReportSubscriptionRun, Long> {

    Optional<ReportSubscriptionRun> findByIdAndIsDeletedFalse(Long id);

    List<ReportSubscriptionRun> findTop20BySubscriptionIdAndIsDeletedFalseOrderByGeneratedAtDesc(Long subscriptionId);
}
