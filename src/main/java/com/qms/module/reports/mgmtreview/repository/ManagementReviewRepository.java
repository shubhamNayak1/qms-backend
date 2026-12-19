package com.qms.module.reports.mgmtreview.repository;

import com.qms.module.reports.mgmtreview.entity.ManagementReview;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ManagementReviewRepository extends JpaRepository<ManagementReview, Long> {

    List<ManagementReview> findAllByIsDeletedFalseOrderByPeriodToDesc();

    /** Every pack, disabled ones included (nothing is deleted). */
    List<ManagementReview> findAllByOrderByPeriodToDesc();

    Optional<ManagementReview> findByIdAndIsDeletedFalse(Long id);

    long countByReportNumberStartingWith(String prefix);

    @Query("SELECT m FROM ManagementReview m " +
           "WHERE m.isDeleted = FALSE AND m.kind = :kind " +
           "AND m.periodFrom = :periodFrom AND m.periodTo = :periodTo")
    Optional<ManagementReview> findByKindAndPeriod(ManagementReview.Kind kind,
                                                   LocalDate periodFrom,
                                                   LocalDate periodTo);

    default Optional<ManagementReview> findMonthlyForPeriod(LocalDate periodFrom, LocalDate periodTo) {
        return findByKindAndPeriod(ManagementReview.Kind.MONTHLY, periodFrom, periodTo);
    }
}
