package com.qms.module.security.accessreview.repository;

import com.qms.module.security.accessreview.entity.AccessReviewLine;
import com.qms.module.security.accessreview.entity.AccessReviewLine.Verdict;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AccessReviewLineRepository extends JpaRepository<AccessReviewLine, Long> {
    Optional<AccessReviewLine> findByIdAndIsDeletedFalse(Long id);

    List<AccessReviewLine> findAllByCycleIdAndIsDeletedFalseOrderByUserIdAsc(Long cycleId);
    List<AccessReviewLine> findAllByCycleIdAndVerdictAndIsDeletedFalse(Long cycleId, Verdict verdict);

    long countByCycleIdAndVerdictAndIsDeletedFalse(Long cycleId, Verdict verdict);
    long countByCycleIdAndIsDeletedFalse(Long cycleId);

    List<AccessReviewLine> findAllByReviewerIdAndVerdictAndIsDeletedFalseOrderByCycleIdDesc(
            Long reviewerId, Verdict verdict);
}
