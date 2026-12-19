package com.qms.module.admin.workflow.repository;

import com.qms.module.admin.workflow.entity.WorkflowTransition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WorkflowTransitionRepository extends JpaRepository<WorkflowTransition, Long> {
    /** Designer view: disabled transitions included (marked "disabled"); the runtime never uses this. */
    List<WorkflowTransition> findAllByDefinitionIdOrderBySortOrderAsc(Long definitionId);

    List<WorkflowTransition> findAllByDefinitionIdAndIsDeletedFalseOrderBySortOrderAsc(Long definitionId);
    List<WorkflowTransition> findAllByDefinitionIdAndFromStatusAndIsDeletedFalseOrderBySortOrderAsc(
            Long definitionId, String fromStatus);
}
