package com.qms.module.qms.deviation.repository;

import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.deviation.entity.Deviation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface DeviationRepository extends JpaRepository<Deviation, Long>, JpaSpecificationExecutor<Deviation> {

    Optional<Deviation> findByIdAndIsDeletedFalse(Long id);
    Optional<Deviation> findByRecordNumberAndIsDeletedFalse(String recordNumber);

    long countByStatusAndIsDeletedFalse(QmsStatus status);
    long countByPriorityAndIsDeletedFalse(Priority priority);

    @Query("SELECT COUNT(d) FROM Deviation d WHERE d.isDeleted = false AND d.dueDate < :today AND d.status NOT IN ('CLOSED','CANCELLED')")
    long countOverdue(@Param("today") LocalDate today);

    // ── Notification queries ─────────────────────────────────

    @Query("""
            SELECT d FROM Deviation d
            WHERE d.isDeleted = false
              AND (  (d.assignedToId = :userId AND d.status NOT IN ('CLOSED','CANCELLED','REJECTED'))
                  OR ((d.raisedById = :userId OR d.assignedToId = :userId) AND d.status = 'REJECTED')
                  )
            ORDER BY d.priority DESC NULLS LAST, d.dueDate ASC NULLS LAST
            """)
    List<Deviation> findActiveForUser(@Param("userId") Long userId);

    /**
     * Deviations that moved to REJECTED, CANCELLED, or CLOSED since :since,
     * where the user was the raiser, assignee, or approver.
     */
    @Query("""
            SELECT d FROM Deviation d
            WHERE d.isDeleted = false
              AND d.status IN ('REJECTED', 'CANCELLED', 'CLOSED')
              AND d.updatedAt >= :since
              AND (d.raisedById = :userId OR d.assignedToId = :userId OR d.approvedById = :userId)
            ORDER BY d.updatedAt DESC
            """)
    List<Deviation> findRecentTerminalForUser(@Param("userId") Long userId,
                                               @Param("since")  LocalDateTime since);

    @Query("""
            SELECT d FROM Deviation d
            WHERE d.isDeleted = false
              AND d.status IN :statuses
            ORDER BY d.priority DESC NULLS LAST, d.dueDate ASC NULLS LAST
            """)
    List<Deviation> findByStatusIn(@Param("statuses") Collection<QmsStatus> statuses);

    /**
     * Phase 4 Stage 7D — repeat-record candidate finder.
     *
     * Returns Deviations other than the current one that match on either
     * the product batch or process area, ordered newest first. The caller
     * ({@link com.qms.module.qms.deviation.controller.DeviationController})
     * caps the result page-side; this is a fuzzy "did we see this before?"
     * helper, not a strict same-batch query.
     */
    @Query("""
            SELECT d FROM Deviation d
            WHERE d.isDeleted = false
              AND (:excludeId IS NULL OR d.id <> :excludeId)
              AND (
                    (:productBatch IS NOT NULL AND d.productBatch = :productBatch)
                 OR (:processArea  IS NOT NULL AND d.processArea  = :processArea)
                  )
            ORDER BY d.createdAt DESC
            """)
    List<Deviation> findRepeatCandidates(@Param("excludeId")    Long   excludeId,
                                          @Param("productBatch") String productBatch,
                                          @Param("processArea")  String processArea);
}
