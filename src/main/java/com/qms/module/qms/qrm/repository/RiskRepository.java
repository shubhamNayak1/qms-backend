package com.qms.module.qms.qrm.repository;

import com.qms.module.qms.qrm.entity.Risk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RiskRepository extends JpaRepository<Risk, Long> {

    List<Risk> findAllByIsDeletedFalseOrderByRpnDesc();

    Optional<Risk> findByIdAndIsDeletedFalse(Long id);

    long countByRiskNumberStartingWith(String prefix);

    List<Risk> findAllByIsDeletedFalseAndRpnGreaterThanEqualAndStatusInOrderByRpnDesc(Integer from, java.util.Collection<Risk.Status> at);
}
