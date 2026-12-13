package com.qms.module.admin.migration.repository;

import com.qms.module.admin.migration.entity.MigrationJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MigrationJobRepository extends JpaRepository<MigrationJob, Long> {
    List<MigrationJob> findAllByIsDeletedFalseOrderByIdDesc();
    Optional<MigrationJob> findByIdAndIsDeletedFalse(Long id);
    long countByJobNumberStartingWith(String prefix);
}
