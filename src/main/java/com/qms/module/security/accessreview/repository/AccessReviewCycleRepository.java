package com.qms.module.security.accessreview.repository;

import com.qms.module.security.accessreview.entity.AccessReviewCycle;
import com.qms.module.security.accessreview.entity.AccessReviewCycle.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AccessReviewCycleRepository extends JpaRepository<AccessReviewCycle, Long> {
    Optional<AccessReviewCycle> findByIdAndIsDeletedFalse(Long id);
    Optional<AccessReviewCycle> findByCodeAndIsDeletedFalse(String code);
    List<AccessReviewCycle>     findAllByIsDeletedFalseOrderByCreatedAtDesc();
    List<AccessReviewCycle>     findAllByStatusAndIsDeletedFalseOrderByCreatedAtDesc(Status status);
}
