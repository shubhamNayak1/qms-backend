package com.qms.module.user.repository;

import com.qms.module.user.entity.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserSessionRepository extends JpaRepository<UserSession, Long> {

    Optional<UserSession> findBySessionKey(String sessionKey);

    List<UserSession> findAllByUserIdAndIsDeletedFalseOrderByLastSeenAtDesc(Long userId);

    @Query("""
        SELECT s FROM UserSession s
        WHERE s.userId   = :userId
          AND s.isDeleted = false
          AND s.revokedAt IS NULL
          AND s.expiresAt > :now
        ORDER BY s.lastSeenAt DESC
    """)
    List<UserSession> findActiveByUser(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE UserSession s SET s.lastSeenAt = :now, s.expiresAt = :until WHERE s.sessionKey = :key")
    void touch(@Param("key") String key, @Param("now") LocalDateTime now, @Param("until") LocalDateTime until);

    /** Sessions still open; those of the BaserasTech support account only for that account itself. */
    @Query("""
        SELECT s FROM UserSession s
        WHERE s.isDeleted = false AND s.revokedAt IS NULL AND s.expiresAt > :now
          AND (:withSupport = true OR s.userId NOT IN (SELECT u.id FROM User u WHERE u.isSystem = true))
        ORDER BY s.lastSeenAt DESC
    """)
    List<UserSession> findAllActive(@Param("now") LocalDateTime now, @Param("withSupport") boolean withSupport);
}
