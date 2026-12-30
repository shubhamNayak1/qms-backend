package com.qms.module.dms.repository;

import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.DocumentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface DocumentRepository extends JpaRepository<Document, Long>, JpaSpecificationExecutor<Document> {

    // ── Lookup ────────────────────────────────────────────────

    Optional<Document> findByIdAndIsDeletedFalse(Long id);

    /** Latest EFFECTIVE version of a document by its doc number. */
    @Query("""
            SELECT d FROM Document d
            WHERE d.docNumber = :docNumber AND d.status = 'EFFECTIVE'
              AND d.isDeleted = false
            ORDER BY d.majorVersion DESC, d.minorVersion DESC
            """)
    Optional<Document> findCurrentEffectiveByDocNumber(@Param("docNumber") String docNumber);

    /** All versions of a document, most recent first. */
    @Query("""
            SELECT d FROM Document d
            WHERE d.docNumber = :docNumber AND d.isDeleted = false
            ORDER BY d.majorVersion DESC, d.minorVersion DESC
            """)
    List<Document> findAllVersionsByDocNumber(@Param("docNumber") String docNumber);

    /** A specific version by doc number + version string. */
    Optional<Document> findByDocNumberAndVersionAndIsDeletedFalse(String docNumber, String version);

    // ── Dashboard counters ────────────────────────────────────

    long countByStatusAndIsDeletedFalse(DocumentStatus status);

    // ── Expiry / review tracking ──────────────────────────────

    @Query("""
            SELECT d FROM Document d
            WHERE d.isDeleted = false
              AND d.status = 'EFFECTIVE'
              AND d.expiryDate BETWEEN :today AND :warningDate
            ORDER BY d.expiryDate ASC
            """)
    List<Document> findExpiringSoon(@Param("today")       LocalDate today,
                                    @Param("warningDate") LocalDate warningDate);

    @Query("""
            SELECT d FROM Document d
            WHERE d.isDeleted = false
              AND d.status = 'EFFECTIVE'
              AND d.expiryDate < :today
            """)
    List<Document> findExpired(@Param("today") LocalDate today);

    @Query("""
            SELECT d FROM Document d
            WHERE d.isDeleted = false
              AND d.status = 'EFFECTIVE'
              AND d.reviewDate BETWEEN :today AND :warningDate
            ORDER BY d.reviewDate ASC
            """)
    List<Document> findDueForReview(@Param("today")       LocalDate today,
                                    @Param("warningDate") LocalDate warningDate);

    /** EFFECTIVE documents past their reviewDate for which no reminder has fired yet. */
    @Query("""
            SELECT d FROM Document d
            WHERE d.isDeleted = false
              AND d.status = 'EFFECTIVE'
              AND d.reviewDate IS NOT NULL
              AND d.reviewDate <= :today
              AND d.reviewDueNotifiedAt IS NULL
            ORDER BY d.reviewDate ASC
            """)
    List<Document> findReviewDueUnnotified(@Param("today") LocalDate today);

    // ── Notification queries (per-owner) ─────────────────────

    /** EFFECTIVE documents owned by the user that are expiring soon. */
    @Query("""
            SELECT d FROM Document d
            WHERE d.isDeleted = false
              AND d.status = 'EFFECTIVE'
              AND d.ownerId = :ownerId
              AND d.expiryDate BETWEEN :today AND :warningDate
            ORDER BY d.expiryDate ASC
            """)
    List<Document> findExpiringSoonForOwner(@Param("ownerId")     Long      ownerId,
                                            @Param("today")       LocalDate today,
                                            @Param("warningDate") LocalDate warningDate);

    /** EFFECTIVE documents owned by the user that are due for periodic review. */
    @Query("""
            SELECT d FROM Document d
            WHERE d.isDeleted = false
              AND d.status = 'EFFECTIVE'
              AND d.ownerId = :ownerId
              AND d.reviewDate BETWEEN :today AND :warningDate
            ORDER BY d.reviewDate ASC
            """)
    List<Document> findDueForReviewForOwner(@Param("ownerId")     Long      ownerId,
                                            @Param("today")       LocalDate today,
                                            @Param("warningDate") LocalDate warningDate);

    // ── Atomic download count increment ───────────────────────

    @Modifying
    @Query("UPDATE Document d SET d.downloadCount = d.downloadCount + 1 WHERE d.id = :id")
    void incrementDownloadCount(@Param("id") Long id);

    /** Published ahead of time and now due to become effective. */
    @Query("""
            SELECT d.id FROM Document d
            WHERE d.isDeleted = false AND d.status = 'APPROVED'
              AND d.publishedAt IS NOT NULL AND d.effectiveDate <= :today
            ORDER BY d.effectiveDate ASC, d.id ASC
            """)
    List<Long> findScheduledDue(@Param("today") LocalDate today);

    // ── Doc number uniqueness check ───────────────────────────

    boolean existsByDocNumberAndIsDeletedFalse(String docNumber);

    /** Every number already given out that begins with this text. */
    @Query("SELECT DISTINCT d.docNumber FROM Document d WHERE d.docNumber LIKE CONCAT(:start, '%')")
    List<String> findDocNumbersStartingWith(@Param("start") String start);

    List<Document> findByDocNumberInAndIsDeletedFalse(java.util.Collection<String> docNumbers);

    @Query("SELECT d FROM Document d WHERE d.isDeleted = false AND d.status = 'EFFECTIVE' AND d.emergencyReason IS NOT NULL AND d.emergencyCheckedAt IS NULL AND d.emergencyCheckBy < :day")
    List<Document> findEmergencyChecksDueBefore(@Param("day") LocalDate day);

    /** Under review with a deadline up to this day. */
    @Query("SELECT d FROM Document d WHERE d.isDeleted = false AND d.status = 'UNDER_REVIEW' AND d.stepDueOn <= :day")
    List<Document> findStepsDueBy(@Param("day") LocalDate day);

    /** Documents in use or in progress with this title or this very file. */
    @Query("""
            SELECT d FROM Document d
            WHERE d.isDeleted = false AND d.status NOT IN ('OBSOLETE', 'WITHDRAWN', 'SUPERSEDED')
              AND (LOWER(TRIM(d.title)) = :title OR d.sha256Checksum = :checksum OR d.sourceChecksum = :checksum)
            ORDER BY d.id
            """)
    List<Document> findSimilar(@Param("title") String title, @Param("checksum") String checksum);

    /** Others who need the same thing wait until this transaction is over: used where the next number or version is chosen. */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext('dms:' || :what))) x", nativeQuery = true)
    Integer waitFor(@Param("what") String what);

    /** The retention time of a type changed: closed documents follow it. */
    @Modifying
    @Query(value = "UPDATE dms_documents SET retain_until = CAST(closed_on + make_interval(years => CAST(:years AS INTEGER)) AS DATE) WHERE category = :type AND closed_on IS NOT NULL", nativeQuery = true)
    void keepFor(@Param("type") String type, @Param("years") Integer years);

    // ── Reminders ─────────────────────────────────────────────

    @Query("SELECT d FROM Document d WHERE d.isDeleted = false AND d.status = 'EFFECTIVE' AND d.reviewDate IN :days")
    List<Document> findReviewDueOn(@Param("days") java.util.Collection<LocalDate> days);

    @Query("SELECT d FROM Document d WHERE d.isDeleted = false AND d.status = 'EFFECTIVE' AND d.expiryDate IN :days")
    List<Document> findExpiringOn(@Param("days") java.util.Collection<LocalDate> days);
}
