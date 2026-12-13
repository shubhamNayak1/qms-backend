package com.qms.module.admin.workflow.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.admin.workflow.entity.WorkflowDefinition;
import com.qms.module.admin.workflow.entity.WorkflowTransition;
import com.qms.module.admin.workflow.repository.WorkflowDefinitionRepository;
import com.qms.module.admin.workflow.repository.WorkflowTransitionRepository;
import com.qms.module.org.service.OrgSecurityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Phase 3 Block #16 — admin workflow designer.
 *
 * Versioned definitions (one per (record_type, version)); only one row
 * per record_type can be active at a time (partial UNIQUE enforces).
 *
 * Draft a new version, add its transitions, activate — the previous
 * active row is flipped to inactive atomically inside activate().
 *
 * The hard-coded QmsWorkflowEngine stays as the ground truth for
 * backward compatibility; this store is read-only until the engine
 * is taught to consult it via WorkflowDesignerService.transitionsFor.
 * That wiring is the next-pass follow-up.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowDesignerService {

    private final WorkflowDefinitionRepository defRepo;
    private final WorkflowTransitionRepository txRepo;
    private final OrgSecurityService           orgSecurity;

    // ── Definitions ──

    @Transactional(readOnly = true)
    public List<WorkflowDefinition> list() {
        return defRepo.findAllByIsDeletedFalseOrderByRecordTypeAscVersionDesc();
    }

    @Transactional(readOnly = true)
    public WorkflowDefinition get(Long id) {
        return defRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("WorkflowDefinition", id));
    }

    @Transactional(readOnly = true)
    public Optional<WorkflowDefinition> activeFor(String recordType) {
        return defRepo.findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(recordType);
    }

    @Transactional(readOnly = true)
    public List<WorkflowTransition> transitions(Long definitionId) {
        return txRepo.findAllByDefinitionIdAndIsDeletedFalseOrderBySortOrderAsc(definitionId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowTransition> transitionsFor(String recordType, String fromStatus) {
        WorkflowDefinition active = defRepo.findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(recordType)
                .orElse(null);
        if (active == null) return List.of();
        return txRepo.findAllByDefinitionIdAndFromStatusAndIsDeletedFalseOrderBySortOrderAsc(
                active.getId(), fromStatus);
    }

    @Transactional
    public WorkflowDefinition createDraft(WorkflowDefinition req) {
        if (req.getRecordType() == null || req.getName() == null) {
            throw AppException.badRequest("recordType and name are required.");
        }
        int version = defRepo.findTopByRecordTypeAndIsDeletedFalseOrderByVersionDesc(req.getRecordType())
                .map(d -> d.getVersion() + 1)
                .orElse(1);
        WorkflowDefinition row = WorkflowDefinition.builder()
                .recordType(req.getRecordType())
                .version(version)
                .name(req.getName())
                .narrative(req.getNarrative())
                .active(false)
                .build();
        return defRepo.save(row);
    }

    @Transactional
    public WorkflowDefinition activate(Long id) {
        WorkflowDefinition def = get(id);
        if (def.isActive()) return def;
        defRepo.findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(def.getRecordType())
                .ifPresent(prev -> {
                    prev.setActive(false);
                    defRepo.save(prev);
                });
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        def.setActive(true);
        def.setActivatedAt(ZoneIds.nowApp());
        def.setActivatedById(me.getId());
        def.setActivatedByName(me.getFullName());
        return defRepo.save(def);
    }

    // ── Transitions ──

    @Transactional
    public WorkflowTransition saveTransition(Long definitionId, WorkflowTransition req) {
        WorkflowDefinition def = get(definitionId);
        if (def.isActive()) {
            throw AppException.badRequest("Cannot edit transitions on an active definition. Draft a new version first.");
        }
        WorkflowTransition row = req.getId() == null ? new WorkflowTransition()
                : txRepo.findById(req.getId())
                        .orElseThrow(() -> AppException.notFound("WorkflowTransition", req.getId()));
        row.setDefinitionId(definitionId);
        row.setFromStatus(req.getFromStatus());
        row.setToStatus(req.getToStatus());
        row.setActionLabel(req.getActionLabel());
        row.setRoleGate(req.getRoleGate());
        row.setExpression(req.getExpression());
        row.setRequireEsign(req.isRequireEsign());
        row.setSortOrder(req.getSortOrder() == null ? 0 : req.getSortOrder());
        return txRepo.save(row);
    }

    @Transactional
    public void deleteTransition(Long id) {
        WorkflowTransition t = txRepo.findById(id)
                .orElseThrow(() -> AppException.notFound("WorkflowTransition", id));
        WorkflowDefinition def = get(t.getDefinitionId());
        if (def.isActive()) {
            throw AppException.badRequest("Cannot delete transitions on an active definition.");
        }
        t.setIsDeleted(true);
        txRepo.save(t);
    }
}
