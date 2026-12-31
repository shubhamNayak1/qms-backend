package com.qms.module.security.accessreview.repository;

import com.qms.module.security.accessreview.entity.AccessReviewLine;
import com.qms.module.security.accessreview.entity.AccessReviewLine.Verdict;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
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

    /** Undecided lines of open cycles that this person may decide: given to them, or to any reviewer. */
    @Query("""
            SELECT l FROM AccessReviewLine l
            WHERE l.isDeleted = false AND l.verdict = 'PENDING' AND l.userId <> :me
              AND (l.reviewerId = :me OR (:reviewer = true AND l.reviewerId IS NULL))
              AND l.cycleId IN (SELECT c.id FROM AccessReviewCycle c WHERE c.isDeleted = false AND c.status = 'OPEN')
            ORDER BY l.cycleId, l.userId, l.roleId
            """)
    List<AccessReviewLine> findWaitingFor(@Param("me") Long me, @Param("reviewer") boolean reviewer);
}
