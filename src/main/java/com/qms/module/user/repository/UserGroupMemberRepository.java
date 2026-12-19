package com.qms.module.user.repository;

import com.qms.module.user.entity.UserGroupMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserGroupMemberRepository extends JpaRepository<UserGroupMember, Long> {

    List<UserGroupMember> findByGroup_IdOrderByRoleInGroupDescAddedAtAsc(Long groupId);

    Optional<UserGroupMember> findByGroup_IdAndUserId(Long groupId, Long userId);

    List<UserGroupMember> findByUserId(Long userId);

    /** Current members only (removed_at IS NULL). */
    List<UserGroupMember> findByGroup_IdAndRemovedAtIsNullOrderByRoleInGroupDescAddedAtAsc(Long groupId);
}
