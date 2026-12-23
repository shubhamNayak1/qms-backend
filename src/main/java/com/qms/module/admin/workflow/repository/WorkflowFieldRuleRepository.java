package com.qms.module.admin.workflow.repository;

import com.qms.module.admin.workflow.entity.WorkflowFieldRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WorkflowFieldRuleRepository extends JpaRepository<WorkflowFieldRule, Long> {
    List<WorkflowFieldRule> findAllByDefinitionId(Long definitionId);
    List<WorkflowFieldRule> findAllByDefinitionIdAndStatus(Long definitionId, String status);
    Optional<WorkflowFieldRule> findByDefinitionIdAndStatusAndFieldKey(Long definitionId, String status, String fieldKey);
}
