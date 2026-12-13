package com.qms.module.admin.migration.repository;

import com.qms.module.admin.migration.entity.MigrationRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MigrationRowRepository extends JpaRepository<MigrationRow, Long> {
    List<MigrationRow> findAllByJobIdAndIsDeletedFalseOrderByRowIndexAsc(Long jobId);
    long countByJobIdAndOutcome(Long jobId, MigrationRow.Outcome outcome);
}
