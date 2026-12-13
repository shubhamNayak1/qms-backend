package com.qms.module.qms.qrm.repository;

import com.qms.module.qms.qrm.entity.RiskReview;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RiskReviewRepository extends JpaRepository<RiskReview, Long> {
    List<RiskReview> findAllByRiskIdAndIsDeletedFalseOrderByReviewedAtDesc(Long riskId);
}
