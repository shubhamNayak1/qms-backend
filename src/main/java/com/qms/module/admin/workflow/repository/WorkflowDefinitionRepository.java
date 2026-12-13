package com.qms.module.admin.workflow.repository;

import com.qms.module.admin.workflow.entity.WorkflowDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinition, Long> {
    List<WorkflowDefinition> findAllByIsDeletedFalseOrderByRecordTypeAscVersionDesc();
    List<WorkflowDefinition> findAllByRecordTypeAndIsDeletedFalseOrderByVersionDesc(String recordType);
    Optional<WorkflowDefinition> findByIdAndIsDeletedFalse(Long id);
    Optional<WorkflowDefinition> findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(String recordType);
    Optional<WorkflowDefinition> findTopByRecordTypeAndIsDeletedFalseOrderByVersionDesc(String recordType);
}
