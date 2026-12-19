package com.qms.module.user.repository;

import com.qms.module.user.entity.UserGroup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserGroupRepository extends JpaRepository<UserGroup, Long> {

    Optional<UserGroup> findByCodeAndIsDeletedFalse(String code);

    boolean existsByCodeAndIsDeletedFalse(String code);

    Optional<UserGroup> findByIdAndIsDeletedFalse(Long id);

    List<UserGroup> findByIsDeletedFalseOrderByNameAsc();

    List<UserGroup> findByIsActiveTrueAndIsDeletedFalseOrderByNameAsc();

    @Query("""
            SELECT g FROM UserGroup g
            JOIN g.members m
            WHERE m.userId = :userId
              AND m.removedAt IS NULL
              AND g.isDeleted = false
              AND g.isActive = true
            ORDER BY g.name ASC
            """)
    List<UserGroup> findActiveGroupsForUser(@Param("userId") Long userId);
}
