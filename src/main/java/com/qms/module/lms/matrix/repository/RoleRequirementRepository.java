package com.qms.module.lms.matrix.repository;

import com.qms.module.lms.matrix.entity.RoleRequirement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RoleRequirementRepository extends JpaRepository<RoleRequirement, Long> {
    List<RoleRequirement> findAllByIsDeletedFalse();
    List<RoleRequirement> findAllByRoleIdAndIsDeletedFalse(Long roleId);
    List<RoleRequirement> findAllByProgramIdAndIsDeletedFalse(Long programId);
    Optional<RoleRequirement> findByRoleIdAndProgramIdAndIsDeletedFalse(Long roleId, Long programId);
}
