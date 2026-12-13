package com.qms.module.qms.apr.repository;

import com.qms.module.qms.apr.entity.Apr;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AprRepository extends JpaRepository<Apr, Long> {

    List<Apr> findAllByIsDeletedFalseOrderByPeriodToDesc();

    List<Apr> findAllByProductNameAndIsDeletedFalseOrderByPeriodToDesc(String product);

    Optional<Apr> findByIdAndIsDeletedFalse(Long id);

    long countByAprNumberStartingWith(String prefix);
}
