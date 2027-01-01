package com.qms.module.qms.common.repository;

import com.qms.module.qms.common.entity.QmsCapaAssessment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface QmsCapaAssessmentRepository
        extends JpaRepository<QmsCapaAssessment, Long> {

    List<QmsCapaAssessment> findAllByCapaIdAndIsDeletedFalseOrderBySequenceNoAsc(Long capaId);

    Optional<QmsCapaAssessment> findByIdAndIsDeletedFalse(Long id);

    long countByCapaIdAndIsDeletedFalse(Long capaId);

    /**
     * How many rows have a final state OTHER than ACCEPTED. Used by the
     * service to decide whether the CAPA can move to EFFECTIVENESS_VERIFIED.
     */

    /** Rows still waiting for the responsible dept to fill. */
    long countByCapaIdAndStatusAndIsDeletedFalse(Long capaId, String status);

    // ─── Scheduler queries ───────────────────────────────────

    /**
     * PENDING rows whose due_date is today or earlier AND that the scheduler
     * has not yet flagged. Drives the once-per-row overdue notification.
     */
    @Query("""
            SELECT a FROM QmsCapaAssessment a
            WHERE a.isDeleted = false
              AND a.status = 'PENDING'
              AND a.dueDate IS NOT NULL
              AND a.dueDate <= :today
              AND a.overdueFlaggedAt IS NULL
            ORDER BY a.dueDate ASC, a.id ASC
            """)
    List<QmsCapaAssessment> findDueOrOverdueUnflagged(@Param("today") LocalDate today);

    /** CAPAs with a check that can be filled in now: its day has come, or QA sent it back. */
    @Query("""
            SELECT DISTINCT a.capaId FROM QmsCapaAssessment a
            WHERE a.isDeleted = false
              AND (a.status = 'REJECTED' OR a.status = 'PENDING' AND (a.dueDate IS NULL OR a.dueDate <= :today))
            """)
    java.util.Set<Long> findCapasToCheck(@Param("today") LocalDate today);

    /** Checks nobody has filled in yet, due by this day. */
    @Query("""
            SELECT a, c FROM QmsCapaAssessment a, Capa c
            WHERE a.capaId = c.id AND a.isDeleted = false AND c.isDeleted = false
              AND a.status IN ('PENDING', 'REJECTED') AND a.dueDate <= :until
              AND c.status IN (com.qms.common.enums.QmsStatus.EFFECTIVENESS_PENDING, com.qms.common.enums.QmsStatus.EFFECTIVENESS_REVIEW)
            ORDER BY a.dueDate
            """)
    List<Object[]> findOpenUntil(@Param("until") LocalDate until);

    /** Count of PENDING rows strictly past their due date — dashboard tile. */
    @Query("""
            SELECT COUNT(a) FROM QmsCapaAssessment a
            WHERE a.isDeleted = false
              AND a.status = 'PENDING'
              AND a.dueDate IS NOT NULL
              AND a.dueDate < :today
            """)
    long countOverdue(@Param("today") LocalDate today);

    /** Count of PENDING rows due in the next <code>days</code> window — dashboard tile. */
    @Query("""
            SELECT COUNT(a) FROM QmsCapaAssessment a
            WHERE a.isDeleted = false
              AND a.status = 'PENDING'
              AND a.dueDate IS NOT NULL
              AND a.dueDate >= :from
              AND a.dueDate <= :to
            """)
    long countDueBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
