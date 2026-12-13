package com.qms.module.user.delegation.repository;

import com.qms.module.user.delegation.entity.UserDelegation;
import com.qms.module.user.delegation.entity.UserDelegation.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserDelegationRepository extends JpaRepository<UserDelegation, Long> {

    Optional<UserDelegation> findByIdAndIsDeletedFalse(Long id);

    List<UserDelegation> findAllByGrantorIdAndIsDeletedFalseOrderByStartAtDesc(Long grantorId);
    List<UserDelegation> findAllByDelegateIdAndIsDeletedFalseOrderByStartAtDesc(Long delegateId);

    /** Live delegations for a grantor at the clock instant — at most one per scope. */
    @Query("""
        SELECT d FROM UserDelegation d
         WHERE d.grantorId = :grantorId
           AND d.isDeleted = false
           AND d.status    = com.qms.module.user.delegation.entity.UserDelegation.Status.ACTIVE
           AND d.startAt  <= :now
           AND d.endAt    >  :now
        """)
    List<UserDelegation> findActiveForGrantor(@Param("grantorId") Long grantorId,
                                              @Param("now") LocalDateTime now);

    /** Rows whose window has flipped — scheduler promotes/expires them. */
    @Query("""
        SELECT d FROM UserDelegation d
         WHERE d.isDeleted = false
           AND ((d.status = com.qms.module.user.delegation.entity.UserDelegation.Status.SCHEDULED AND d.startAt <= :now)
             OR (d.status = com.qms.module.user.delegation.entity.UserDelegation.Status.ACTIVE    AND d.endAt   <= :now))
        """)
    List<UserDelegation> findDueTransitions(@Param("now") LocalDateTime now);

    /** Overlap guard — reject a new row that overlaps any existing live row for the same grantor+scope. */
    @Query("""
        SELECT COUNT(d) FROM UserDelegation d
         WHERE d.grantorId = :grantorId
           AND d.isDeleted = false
           AND d.status IN (com.qms.module.user.delegation.entity.UserDelegation.Status.SCHEDULED,
                            com.qms.module.user.delegation.entity.UserDelegation.Status.ACTIVE)
           AND d.scope   = :scope
           AND d.startAt <  :endAt
           AND d.endAt   >  :startAt
        """)
    long countOverlapping(@Param("grantorId") Long grantorId,
                          @Param("scope")     UserDelegation.Scope scope,
                          @Param("startAt")   LocalDateTime startAt,
                          @Param("endAt")     LocalDateTime endAt);
}
