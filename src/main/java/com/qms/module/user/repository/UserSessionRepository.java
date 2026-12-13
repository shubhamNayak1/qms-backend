package com.qms.module.user.repository;

import com.qms.module.user.entity.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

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
        ORDER BY s.lastSeenAt DESC
    """)
    List<UserSession> findActiveByUser(@Param("userId") Long userId);

    List<UserSession> findAllByIsDeletedFalseAndRevokedAtIsNullOrderByLastSeenAtDesc();
}
