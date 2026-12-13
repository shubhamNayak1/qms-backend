package com.qms.module.reports.subscription.repository;

import com.qms.module.reports.subscription.entity.ReportSubscription;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ReportSubscriptionRepository extends JpaRepository<ReportSubscription, Long> {

    List<ReportSubscription> findAllByUserIdAndIsDeletedFalseOrderByIdDesc(Long userId);

    Optional<ReportSubscription> findByIdAndIsDeletedFalse(Long id);

    List<ReportSubscription> findAllByEnabledTrueAndIsDeletedFalseAndNextDueAtLessThanEqual(LocalDateTime cutoff);
}
