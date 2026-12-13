package com.qms.module.lms.matrix.repository;

import com.qms.module.lms.matrix.entity.UserRequirement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRequirementRepository extends JpaRepository<UserRequirement, Long> {
    List<UserRequirement> findAllByUserIdAndIsDeletedFalse(Long userId);
    List<UserRequirement> findAllByProgramIdAndIsDeletedFalse(Long programId);
    Optional<UserRequirement> findByUserIdAndProgramIdAndIsDeletedFalse(Long userId, Long programId);
}
