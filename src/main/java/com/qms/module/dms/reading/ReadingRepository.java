package com.qms.module.dms.reading;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ReadingRepository extends JpaRepository<Reading, Long> {
    List<Reading> findByDocumentIdOrderByUserNameAsc(Long documentId);

    Optional<Reading> findByDocumentIdAndUserId(Long documentId, Long userId);

    @Query("SELECT r FROM Reading r WHERE r.userId = :userId AND r.readAt IS NULL AND r.endedAt IS NULL ORDER BY r.dueOn, r.id")
    List<Reading> findOpenOf(@Param("userId") Long userId);

    @Query("SELECT r FROM Reading r WHERE r.readAt IS NULL AND r.endedAt IS NULL AND r.dueOn <= :day")
    List<Reading> findOpenDueBy(@Param("day") LocalDate day);
}
