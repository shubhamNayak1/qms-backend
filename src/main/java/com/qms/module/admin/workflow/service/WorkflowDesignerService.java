package com.qms.module.admin.workflow.service;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.admin.workflow.entity.WorkflowFieldRule;
import com.qms.module.qms.common.workflow.StageFormFields;
import java.util.*;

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
    private final com.qms.module.admin.workflow.repository.WorkflowFieldRuleRepository fieldRepo;
    private final OrgSecurityService           orgSecurity;
    // Phase 4 Stage 9D — activation is a Part-11 attestation.
    private final com.qms.module.qms.common.service.EsignatureService esignatureService;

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
        return txRepo.findAllByDefinitionIdOrderBySortOrderAsc(definitionId);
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
    public WorkflowDefinition activate(Long id, String signaturePassword, String reason) {
        WorkflowDefinition def = get(id);
        if (def.isActive()) return def;

        // Phase 4 Stage 9D — Part-11 attestation.
        // A workflow activation re-routes every subsequent transition
        // across every live record of this record_type. Reason + signed
        // password are captured so the audit trail names who flipped
        // the flow, from which version to which, and why.
        if (reason == null || reason.isBlank()) {
            throw AppException.badRequest("A reason is required to activate a workflow.");
        }
        Integer previousVersion = defRepo
                .findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(def.getRecordType())
                .map(WorkflowDefinition::getVersion).orElse(null);
        esignatureService.require(signaturePassword, "WORKFLOW_ACTIVATE",
                "WORKFLOW", def.getId(), def.getRecordType() + "·v" + def.getVersion(),
                "WORKFLOW_ACTIVATE",
                previousVersion == null ? "none" : ("v" + previousVersion),
                reason);

        defRepo.findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(def.getRecordType())
                .ifPresent(prev -> {
                    prev.setActive(false);
                    // Written first: the database allows one active version per record type.
                    defRepo.saveAndFlush(prev);
                });
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        def.setActive(true);
        def.setActivatedAt(ZoneIds.nowApp());
        def.setActivatedById(me.getId());
        def.setActivatedByName(me.getFullName());
        return defRepo.save(def);
    }

    /**
     * Go back to the built-in workflow: the active version is switched off,
     * not removed, and can be activated again. Signed like an activation,
     * because it re-routes every live record of the type in the same way.
     */
    @Transactional
    public void useBuiltIn(String recordType, String signaturePassword, String reason) {
        if (reason == null || reason.isBlank()) {
            throw AppException.badRequest("A reason is required to go back to the built-in workflow.");
        }
        WorkflowDefinition active = activeFor(recordType).orElseThrow(() ->
                AppException.badRequest("The built-in workflow is already in use for " + recordType + "."));
        esignatureService.require(signaturePassword, "WORKFLOW_ACTIVATE",
                "WORKFLOW", active.getId(), active.getRecordType() + "·v" + active.getVersion(),
                "WORKFLOW_USE_BUILT_IN", "built-in", reason);
        active.setActive(false);
        defRepo.save(active);
    }

    // ── Form fields ──

    /**
     * A field as one workflow version sets it.
     *
     * @param locked     cannot be changed (mandatory, or not driven by these settings)
     * @param canRequire false for yes/no switches
     */
    public record StageField(String key, String label, boolean locked, boolean canRequire,
                             String dependsOn, boolean visible, boolean required) {}

    /** The form of one step. definitionId null = the built-in workflow. */
    @Transactional(readOnly = true)
    public List<StageField> stageFields(Long definitionId, QmsRecordType type, QmsStatus status) {
        List<StageFormFields.FormField> form = StageFormFields.of(type, status);
        if (form.isEmpty()) return List.of();
        Map<String, WorkflowFieldRule> rules = new HashMap<>();
        if (definitionId != null) {
            fieldRepo.findAllByDefinitionIdAndStatus(definitionId, status.name())
                    .forEach(r -> rules.put(r.getFieldKey(), r));
        }
        Set<String> hidden = new HashSet<>();
        List<StageField> out = new ArrayList<>();
        for (StageFormFields.FormField f : form) {
            WorkflowFieldRule rule = f.locked() ? null : rules.get(f.key());
            boolean canRequire = f.kind() == StageFormFields.Kind.OPTIONAL;
            // A field that belongs to a hidden switch is hidden with it.
            boolean visible = (rule == null || rule.isVisible()) && !hidden.contains(f.dependsOn());
            if (!visible) hidden.add(f.key());
            boolean required = f.kind() == StageFormFields.Kind.MANDATORY
                    || (canRequire && visible && rule != null && rule.isRequired());
            out.add(new StageField(f.key(), f.label(), f.locked(), canRequire, f.dependsOn(), visible, required));
        }
        return out;
    }

    /** The form of one step in the workflow that is live now. */
    @Transactional(readOnly = true)
    public List<StageField> liveStageFields(QmsRecordType type, QmsStatus status) {
        return stageFields(activeFor(type.name()).map(WorkflowDefinition::getId).orElse(null), type, status);
    }

    /** Every step's form in one version. */
    @Transactional(readOnly = true)
    public Map<String, List<StageField>> fields(Long definitionId) {
        QmsRecordType type = QmsRecordType.valueOf(get(definitionId).getRecordType());
        Map<String, List<StageField>> out = new TreeMap<>();
        StageFormFields.statuses(type).forEach(s -> out.put(s.name(), stageFields(definitionId, type, s)));
        return out;
    }

    public record FieldSetting(String status, String fieldKey, boolean visible, boolean required) {}

    @com.qms.module.audit.annotation.Audited(action = com.qms.common.enums.AuditAction.UPDATE,
             module = com.qms.common.enums.AuditModule.SYSTEM,
             entityType = "WorkflowFieldRule", entityIdArgIndex = 0,
             description = "Workflow form field setting changed")
    @Transactional
    public WorkflowFieldRule saveField(Long definitionId, FieldSetting req) {
        WorkflowDefinition def = get(definitionId);
        if (def.isActive()) {
            throw AppException.badRequest("Cannot edit the forms of an active definition. Draft a new version first.");
        }
        QmsRecordType type = QmsRecordType.valueOf(def.getRecordType());
        StageFormFields.FormField field = StageFormFields.statuses(type).stream()
                .filter(s -> s.name().equals(req.status()))
                .flatMap(s -> StageFormFields.of(type, s).stream())
                .filter(f -> f.key().equals(req.fieldKey())).findFirst()
                .orElseThrow(() -> AppException.badRequest("This step has no such field."));
        if (field.locked()) {
            throw AppException.badRequest(field.label() + " cannot be changed on this step.");
        }
        if (req.required() && field.kind() != StageFormFields.Kind.OPTIONAL) {
            throw AppException.badRequest(field.label() + " is a yes/no field, so it cannot be required.");
        }
        if (req.required() && !req.visible()) {
            throw AppException.badRequest("A hidden field cannot be required.");
        }
        WorkflowFieldRule row = fieldRepo
                .findByDefinitionIdAndStatusAndFieldKey(definitionId, req.status(), req.fieldKey())
                .orElseGet(() -> WorkflowFieldRule.builder().definitionId(definitionId)
                        .status(req.status()).fieldKey(req.fieldKey()).build());
        row.setVisible(req.visible());
        row.setRequired(req.required());
        return fieldRepo.save(row);
    }

    /** A new draft starts with the form settings of the version it copies. */
    @Transactional
    public void copyFields(Long fromDefinitionId, Long toDefinitionId) {
        fieldRepo.saveAll(fieldRepo.findAllByDefinitionId(fromDefinitionId).stream()
                .map(r -> WorkflowFieldRule.builder().definitionId(toDefinitionId).status(r.getStatus())
                        .fieldKey(r.getFieldKey()).visible(r.isVisible()).required(r.isRequired()).build())
                .toList());
    }

    // ── Transitions ──

    @Transactional
    public WorkflowTransition saveTransition(Long definitionId, WorkflowTransition req) {
        WorkflowDefinition def = get(definitionId);
        if (def.isActive()) {
            throw AppException.badRequest("Cannot edit transitions on an active definition. Draft a new version first.");
        }
        requireKnownMove(def.getRecordType(), req);
        boolean taken = txRepo.findAllByDefinitionIdOrderBySortOrderAsc(definitionId).stream()
                .anyMatch(t -> !t.getId().equals(req.getId())
                        && t.getFromStatus().equals(req.getFromStatus())
                        && t.getToStatus().equals(req.getToStatus()));
        if (taken) {
            throw AppException.badRequest("This version already has a transition between these two statuses. "
                    + "Edit it, or enable it if it is disabled.");
        }
        WorkflowTransition row = req.getId() == null ? new WorkflowTransition()
                : txRepo.findById(req.getId())
                        .orElseThrow(() -> AppException.notFound("WorkflowTransition", req.getId()));
        if (row.getId() != null && !definitionId.equals(row.getDefinitionId())) {
            throw AppException.badRequest("That transition belongs to another workflow version.");
        }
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

    /** Only statuses this record type really uses: anything else would strand records. */
    private static void requireKnownMove(String recordType, WorkflowTransition req) {
        if (req.getActionLabel() == null || req.getActionLabel().isBlank()) {
            throw AppException.badRequest("Action label is required.");
        }
        List<String> known = com.qms.module.qms.common.workflow.WorkflowTransition
                .statuses(com.qms.common.enums.QmsRecordType.valueOf(recordType)).stream().map(Enum::name).toList();
        if (!known.contains(req.getFromStatus()) || !known.contains(req.getToStatus())) {
            throw AppException.badRequest("From and To must be statuses used by " + recordType + ": " + known + ".");
        }
        if (req.getFromStatus().equals(req.getToStatus())) {
            throw AppException.badRequest("From and To must differ.");
        }
    }

    /**
     * Transitions are never deleted: a disabled transition stays in the
     * designer and is ignored at runtime. Only draft definitions can change.
     */
    @com.qms.module.audit.annotation.Audited(action = com.qms.common.enums.AuditAction.DISABLE,
             module = com.qms.common.enums.AuditModule.SYSTEM,
             entityType = "WorkflowTransition", entityIdArgIndex = 0, captureNewValue = false,
             description = "Workflow transition disabled")
    @Transactional
    public void disableTransition(Long id) { setTransitionDisabled(id, true); }

    @com.qms.module.audit.annotation.Audited(action = com.qms.common.enums.AuditAction.ENABLE,
             module = com.qms.common.enums.AuditModule.SYSTEM,
             entityType = "WorkflowTransition", entityIdArgIndex = 0, captureNewValue = false,
             description = "Workflow transition enabled")
    @Transactional
    public void enableTransition(Long id) { setTransitionDisabled(id, false); }

    private void setTransitionDisabled(Long id, boolean disabled) {
        WorkflowTransition t = txRepo.findById(id)
                .orElseThrow(() -> AppException.notFound("WorkflowTransition", id));
        WorkflowDefinition def = get(t.getDefinitionId());
        if (def.isActive()) {
            throw AppException.badRequest("Cannot change transitions on an active definition. Draft a new version first.");
        }
        t.setIsDeleted(disabled);
        txRepo.save(t);
    }
}
