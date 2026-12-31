package com.qms.module.admin.workflow.service;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.admin.workflow.entity.WorkflowFieldRule;
import com.qms.module.qms.common.workflow.StageFormFields;
import java.util.*;

import com.qms.common.exception.AppException;
import com.qms.common.util.PerRequest;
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

    private static final String LIVE = "live-workflow:", LIVE_MOVES = "live-workflow-moves:";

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
        return PerRequest.get(LIVE + recordType,
                () -> defRepo.findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(recordType));
    }

    /** Every button of the live version, switched-off ones included. Read once per request. */
    @Transactional(readOnly = true)
    public List<WorkflowTransition> liveTransitions(String recordType) {
        return PerRequest.get(LIVE_MOVES + recordType,
                () -> activeFor(recordType).map(d -> transitions(d.getId())).orElse(List.of()));
    }

    /** The live version changed: read it again. */
    private static void forgetLive(String recordType) {
        PerRequest.forget(LIVE + recordType);
        PerRequest.forget(LIVE_MOVES + recordType);
    }

    @Transactional(readOnly = true)
    public List<WorkflowTransition> transitions(Long definitionId) {
        return txRepo.findAllByDefinitionIdOrderBySortOrderAsc(definitionId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowTransition> transitionsFor(String recordType, String fromStatus) {
        return liveTransitions(recordType).stream()
                .filter(t -> t.getFromStatus().equals(fromStatus) && !Boolean.TRUE.equals(t.getIsDeleted()))
                .toList();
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
        forgetLive(def.getRecordType());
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
        WorkflowDefinition active = defRepo.findFirstByRecordTypeAndActiveTrueAndIsDeletedFalse(recordType).orElseThrow(() ->
                AppException.badRequest("The built-in workflow is already in use for " + recordType + "."));
        esignatureService.require(signaturePassword, "WORKFLOW_ACTIVATE",
                "WORKFLOW", active.getId(), active.getRecordType() + "·v" + active.getVersion(),
                "WORKFLOW_USE_BUILT_IN", "built-in", reason);
        active.setActive(false);
        defRepo.save(active);
        forgetLive(recordType);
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

    // ── Saving a draft ──

    /** One button of a step. A step has at most one button to each other step. */
    public record MoveSetting(String fromStatus, String toStatus, String actionLabel, String roleGate,
                              boolean requireEsign, Integer sortOrder, boolean disabled) {}

    /**
     * Applies all changes made in the designer to a draft: every one is saved, or none.
     * Buttons are never deleted; one that is switched off stays listed and is ignored by records.
     *
     * @return what changed, in words, for the audit trail
     */
    @Transactional
    public List<String> saveContent(Long definitionId, List<MoveSetting> moves, List<FieldSetting> fields) {
        WorkflowDefinition def = get(definitionId);
        if (def.isActive()) {
            throw AppException.badRequest("Cannot edit an active workflow. Draft a new version first.");
        }
        Map<String, WorkflowTransition> rows = new LinkedHashMap<>();
        transitions(definitionId).forEach(t -> rows.put(t.getFromStatus() + ">" + t.getToStatus(), t));
        List<String> changes = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (MoveSetting m : moves == null ? List.<MoveSetting>of() : moves) {
            requireKnownMove(def.getRecordType(), m);
            String key = m.fromStatus() + ">" + m.toStatus();
            if (!seen.add(key)) {
                throw AppException.badRequest("There are two buttons from " + m.fromStatus() + " to " + m.toStatus() + ".");
            }
            WorkflowTransition row = rows.get(key);
            String label = m.actionLabel().trim();
            String gate = m.roleGate() == null || m.roleGate().isBlank() ? null : m.roleGate().trim();
            String at = m.fromStatus() + " to " + m.toStatus() + ": ";
            if (row == null) {
                row = WorkflowTransition.builder().definitionId(definitionId)
                        .fromStatus(m.fromStatus()).toStatus(m.toStatus()).build();
                rows.put(key, row);
                changes.add(at + "button \"" + label + "\" added");
            } else {
                if (!label.equals(row.getActionLabel())) {
                    changes.add(at + "button \"" + row.getActionLabel() + "\" renamed \"" + label + "\"");
                }
                String oldGate = row.getRoleGate() == null || row.getRoleGate().isBlank() ? null : row.getRoleGate();
                if (!Objects.equals(oldGate, gate)) changes.add(at + "extra role " + oldGate + " changed to " + gate);
                if (m.disabled() != Boolean.TRUE.equals(row.getIsDeleted())) {
                    changes.add(at + "button turned " + (m.disabled() ? "off" : "on"));
                }
                if (m.sortOrder() != null && !m.sortOrder().equals(row.getSortOrder())) changes.add(at + "order changed");
            }
            row.setActionLabel(label);
            row.setRoleGate(gate);
            row.setRequireEsign(m.requireEsign());
            row.setSortOrder(m.sortOrder() == null ? 0 : m.sortOrder());
            row.setIsDeleted(m.disabled());
        }
        rows.values().stream().map(WorkflowTransition::getFromStatus).distinct().forEach(from -> {
            if (rows.values().stream().allMatch(t -> !t.getFromStatus().equals(from)
                    || Boolean.TRUE.equals(t.getIsDeleted()))) {
                throw AppException.badRequest("Every step needs at least one button that is on: " + from + ".");
            }
        });
        txRepo.saveAll(rows.values());

        for (FieldSetting f : fields == null ? List.<FieldSetting>of() : fields) {
            saveField(definitionId, f);
            changes.add(f.status() + " field " + f.fieldKey() + ": "
                    + (!f.visible() ? "hidden" : f.required() ? "required" : "optional"));
        }
        return changes;
    }

    /** Only statuses this record type really uses: anything else would strand records. */
    private static void requireKnownMove(String recordType, MoveSetting req) {
        if (req.actionLabel() == null || req.actionLabel().isBlank()) {
            throw AppException.badRequest("Every button needs a name.");
        }
        List<String> known = com.qms.module.qms.common.workflow.WorkflowTransition
                .statuses(QmsRecordType.valueOf(recordType)).stream().map(Enum::name).toList();
        if (!known.contains(req.fromStatus()) || !known.contains(req.toStatus())) {
            throw AppException.badRequest("From and To must be statuses used by " + recordType + ": " + known + ".");
        }
        if (req.fromStatus().equals(req.toStatus())) {
            throw AppException.badRequest("A button must go to another step.");
        }
    }
}
