package com.qms.module.reports.custom.repository;

import com.qms.module.reports.custom.entity.CustomReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface CustomReportRepository extends JpaRepository<CustomReport, Long> {

    Optional<CustomReport> findByIdAndIsDeletedFalse(Long id);

    @Query("""
        SELECT r FROM CustomReport r
         WHERE (r.isDeleted = false AND (r.ownerId = :userId OR r.shared = true))
            OR (r.isDeleted = true AND r.ownerId = :userId)
         ORDER BY r.createdAt DESC NULLS LAST, r.id DESC
    """)
    List<CustomReport> findVisibleTo(Long userId);

    @Query("""
        SELECT r FROM CustomReport r
         ORDER BY r.createdAt DESC NULLS LAST, r.id DESC
    """)
    List<CustomReport> findAllVisible();
}
