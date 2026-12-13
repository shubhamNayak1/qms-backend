package com.qms.module.qms.qrm.repository;

import com.qms.module.qms.qrm.entity.RiskControl;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RiskControlRepository extends JpaRepository<RiskControl, Long> {
    List<RiskControl> findAllByRiskIdAndIsDeletedFalseOrderByIdAsc(Long riskId);
}
