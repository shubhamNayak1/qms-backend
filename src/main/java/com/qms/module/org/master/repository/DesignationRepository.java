package com.qms.module.org.master.repository;

import com.qms.module.org.master.entity.Designation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DesignationRepository extends JpaRepository<Designation, Long> {
    List<Designation> findAllByIsDeletedFalseOrderByTitleAsc();
    List<Designation> findAllByIsActiveTrueAndIsDeletedFalseOrderByRankLevelDesc();
    Optional<Designation> findByIdAndIsDeletedFalse(Long id);
    Optional<Designation> findByCodeAndIsDeletedFalse(String code);
}
