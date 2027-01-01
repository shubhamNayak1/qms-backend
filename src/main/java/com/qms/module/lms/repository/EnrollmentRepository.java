package com.qms.module.lms.repository;

import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.enums.EnrollmentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface EnrollmentRepository extends JpaRepository<Enrollment, Long>, JpaSpecificationExecutor<Enrollment> {

    Optional<Enrollment> findByIdAndIsDeletedFalse(Long id);

    /** The newest training of this person in this course. */
    Optional<Enrollment> findFirstByUserIdAndProgram_IdAndIsDeletedFalseOrderByIdDesc(Long userId, Long programId);

    List<Enrollment> findByUserIdAndIsDeletedFalse(Long userId);

    @Query("""
            SELECT e FROM Enrollment e
            WHERE (:userId     IS NULL OR e.userId      = :userId)
              AND (:programId  IS NULL OR e.program.id  = :programId)
              AND (:status     IS NULL OR e.status      = :status)
              AND (:department IS NULL OR e.userDepartment = :department)
              AND (:overdue    IS NULL OR :overdue = false
                   OR (e.dueDate < CURRENT_DATE AND e.status NOT IN ('COMPLETED','WAIVED','CANCELLED','EXPIRED','RETRAINING')))
            """)
    Page<Enrollment> search(@Param("userId")     Long             userId,
                            @Param("programId")  Long             programId,
                            @Param("status")     EnrollmentStatus status,
                            @Param("department") String           department,
                            @Param("overdue")    Boolean          overdue,
                            Pageable pageable);

    // ── Dashboard & compliance queries ────────────────────────

    long countByIsDeletedFalse();

    long countByStatusAndIsDeletedFalse(EnrollmentStatus status);

    long countByProgram_IdAndStatusAndIsDeletedFalse(Long programId, EnrollmentStatus status);

    /** Every live assignment of a program except the given status (used with CANCELLED). */
    long countByProgram_IdAndStatusNotInAndIsDeletedFalse(Long programId, java.util.Collection<EnrollmentStatus> status);

    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.isDeleted  = false
              AND e.isBackdated = false
              AND e.dueDate < :today
              AND e.status NOT IN ('COMPLETED','WAIVED','CANCELLED','EXPIRED','RETRAINING')
            """)
    List<Enrollment> findOverdue(@Param("today") LocalDate today);

    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.isDeleted  = false
              AND e.isBackdated = false
              AND e.dueDate BETWEEN :today AND :warningDate
              AND e.status NOT IN ('COMPLETED','WAIVED','CANCELLED','EXPIRED','RETRAINING')
            """)
    List<Enrollment> findDueSoon(@Param("today")       LocalDate today,
                                 @Param("warningDate") LocalDate warningDate);

    @Query("""
            SELECT COUNT(e) FROM Enrollment e
            WHERE e.isDeleted = false
              AND e.userId = :userId
              AND e.status IN ('ENROLLED','IN_PROGRESS')
            """)
    long countPendingByUser(@Param("userId") Long userId);

    /** Compliance rate for a given program: % of non-cancelled enrollments that are COMPLETED/WAIVED. */
    @Query("""
            SELECT
              COUNT(CASE WHEN e.status IN ('COMPLETED','WAIVED') THEN 1 END) * 100.0 /
              NULLIF(COUNT(CASE WHEN e.status NOT IN ('CANCELLED','EXPIRED','RETRAINING') THEN 1 END), 0)
            FROM Enrollment e
            WHERE e.program.id = :programId AND e.isDeleted = false
            """)
    Double getComplianceRateForProgram(@Param("programId") Long programId);

    // ── Notification queries (per-user) ───────────────────────

    /** Overdue enrollments for a specific user. */
    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.isDeleted  = false
              AND e.isBackdated = false
              AND e.userId = :userId
              AND e.dueDate < :today
              AND e.status NOT IN ('COMPLETED','WAIVED','CANCELLED','EXPIRED','RETRAINING')
            ORDER BY e.dueDate ASC
            """)
    List<Enrollment> findOverdueForUser(@Param("userId") Long userId,
                                        @Param("today")  LocalDate today);

    /** Enrollments due within the warning window for a specific user. */
    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.isDeleted  = false
              AND e.isBackdated = false
              AND e.userId = :userId
              AND e.dueDate BETWEEN :today AND :warningDate
              AND e.status NOT IN ('COMPLETED','WAIVED','CANCELLED','EXPIRED','RETRAINING')
            ORDER BY e.dueDate ASC
            """)
    List<Enrollment> findDueSoonForUser(@Param("userId")      Long      userId,
                                        @Param("today")       LocalDate today,
                                        @Param("warningDate") LocalDate warningDate);

    // ── Phase 4 Stage 8C (TM-33) — SOP refresher candidates ───
    //
    // Returns the most-recently-COMPLETED enrollment per (user, program)
    // for every program that has a refresher window set, where no open
    // follow-on enrollment already exists for the same user+program.
    // The scheduler evaluates the per-program cutoff in Java because
    // each program may carry a different refresherIntervalMonths.
    //
    // An "open follow-on" is any non-terminal enrollment newer than the
    // completed one — ALLOCATED / ENROLLED / IN_PROGRESS / FAILED /
    // RETRAINING / any PENDING_* review state.
    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.isDeleted = false
              AND e.status = 'COMPLETED'
              AND e.completedAt IS NOT NULL
              AND e.program.refresherIntervalMonths IS NOT NULL
              AND NOT EXISTS (
                  SELECT 1 FROM Enrollment o
                  WHERE o.isDeleted = false
                    AND o.userId    = e.userId
                    AND o.program.id = e.program.id
                    AND o.id        <> e.id
                    AND o.createdAt > e.completedAt
                    AND o.status NOT IN ('COMPLETED','CANCELLED','WAIVED','EXPIRED','RETRAINING')
              )
              AND e.id = (
                  SELECT MAX(l.id) FROM Enrollment l
                  WHERE l.isDeleted = false
                    AND l.userId    = e.userId
                    AND l.program.id = e.program.id
                    AND l.status    = 'COMPLETED'
              )
            """)
    List<Enrollment> findRefresherCandidates();

    /** People whose newest training in this course is finished. */
    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.program.id = :programId AND e.isDeleted = false AND e.status = 'COMPLETED'
              AND e.id = (SELECT MAX(l.id) FROM Enrollment l WHERE l.isDeleted = false AND l.userId = e.userId AND l.program.id = :programId)
            """)
    List<Enrollment> findLatestCompleted(@Param("programId") Long programId);

    List<Enrollment> findByProgram_IdAndAssignmentReasonAndIsDeletedFalse(Long programId, String reason);

    List<Enrollment> findByProgram_IdAndStatusInAndIsDeletedFalse(Long programId, java.util.Collection<EnrollmentStatus> statuses);

    /** Approved documents, not in use yet, of the courses this person is taking or took. */
    @Query("""
            SELECT d.id FROM Document d
            WHERE d.status = com.qms.module.dms.enums.DocumentStatus.APPROVED AND EXISTS (
                SELECT 1 FROM Enrollment e WHERE e.userId = :userId AND e.isDeleted = false
                  AND e.status NOT IN ('CANCELLED','EXPIRED','RETRAINING','WAIVED')
                  AND (EXISTS (SELECT 1 FROM ProgramContent c WHERE c.program = e.program AND c.dmsDocumentId = d.id)
                    OR EXISTS (SELECT 1 FROM ProgramDocumentLink l WHERE l.program = e.program AND l.dmsDocumentId = d.id)))
            """)
    java.util.Set<Long> findApprovedDocumentsOf(@Param("userId") Long userId);

    /** Late trainings of the people in these departments. */
    @Query("""
            SELECT COUNT(e) FROM Enrollment e, User u
            WHERE u.id = e.userId AND u.departmentId IN :departments AND u.id <> :me AND u.isActive = true AND u.isDeleted = false
              AND e.isDeleted = false AND e.isBackdated = false AND e.dueDate < :today
              AND e.status NOT IN ('COMPLETED','WAIVED','CANCELLED','EXPIRED','RETRAINING','PENDING_REVIEW','PENDING_HR_REVIEW','PENDING_QA_APPROVAL')
            """)
    long countOverdueIn(@Param("departments") java.util.Collection<Long> departments, @Param("me") Long me, @Param("today") LocalDate today);

    /** Qualified trainers of a course who have an account. */
    @Query(value = "SELECT t.user_id FROM lms_trainer t JOIN lms_trainer_program tp ON tp.trainer_id = t.id WHERE t.active AND t.user_id IS NOT NULL AND tp.program_id = :programId", nativeQuery = true)
    List<Long> findTrainersOf(@Param("programId") Long programId);

    /** The trainee has done their part and somebody else has to look at it. */
    @Query("""
            SELECT e FROM Enrollment e JOIN FETCH e.program
            WHERE e.isDeleted = false AND e.status IN ('PENDING_REVIEW','PENDING_HR_REVIEW','PENDING_QA_APPROVAL')
            ORDER BY e.id
            """)
    List<Enrollment> findWithReviewer();
}
