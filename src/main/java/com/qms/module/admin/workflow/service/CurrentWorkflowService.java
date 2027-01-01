package com.qms.module.admin.workflow.service;

import com.qms.module.qms.common.access.QmsStageRules;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.admin.workflow.entity.WorkflowDefinition;
import com.qms.module.admin.workflow.entity.WorkflowTransition;
import com.qms.module.admin.workflow.repository.WorkflowTransitionRepository;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.workflow.QmsWorkflowEngine;
import com.qms.module.qms.common.workflow.WorkflowRuleResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

import static com.qms.common.enums.QmsStatus.*;

/**
 * Describes the workflow that is live right now for a record type, whether it
 * comes from an active designer version or from the built-in graph, and starts
 * new drafts as a copy of it so an admin edits the real flow rather than an
 * empty page.
 */
@Service
@RequiredArgsConstructor
public class CurrentWorkflowService {

    /** Record types that move through the QMS workflow engine. */
    private static final Set<QmsRecordType> SUPPORTED = EnumSet.of(
            QmsRecordType.CAPA, QmsRecordType.DEVIATION, QmsRecordType.INCIDENT,
            QmsRecordType.MARKET_COMPLAINT, QmsRecordType.CHANGE_CONTROL);

    private static final Map<QmsStatus, String> NAMES = Map.ofEntries(
            Map.entry(DRAFT, "Draft"),
            Map.entry(PENDING_REVIEW, "peer review"),
            Map.entry(PENDING_HOD, "HOD assessment"),
            Map.entry(PENDING_QA_REVIEW, "QA evaluation"),
            Map.entry(PENDING_INVESTIGATION, "QA investigation"),
            Map.entry(PENDING_DEPT_COMMENT, "dept comments"),
            Map.entry(PENDING_RA_REVIEW, "RA evaluation"),
            Map.entry(PENDING_CUSTOMER_COMMENT, "customer comment"),
            Map.entry(PENDING_SITE_HEAD, "Site Head"),
            Map.entry(PENDING_HEAD_QA, "Head QA approval"),
            Map.entry(PENDING_ATTACHMENTS, "dept attachments"),
            Map.entry(PENDING_VERIFICATION, "verification"),
            Map.entry(PENDING_VERIFICATION_REVIEW, "verification review"),
            Map.entry(PENDING_CLOSURE, "closure by the initiator"),
            Map.entry(PENDING_CLOSURE_HOD, "HOD closure"),
            Map.entry(PENDING_FINAL_CLOSURE, "final closure"),
            Map.entry(EFFECTIVENESS_PENDING, "effectiveness check"),
            Map.entry(EFFECTIVENESS_REVIEW, "effectiveness review"),
            Map.entry(EFFECTIVENESS_VERIFIED, "effectiveness verified"),
            Map.entry(EFFECTIVENESS_FAILED, "not effective"));

    /** Not a step of the route: outcomes and post-closure checks. */
    private static final Set<QmsStatus> OFF_ROUTE = EnumSet.of(DRAFT, REJECTED, CANCELLED, REOPENED,
            DEVIATION_SPAWNED, EFFECTIVENESS_PENDING, EFFECTIVENESS_REVIEW, EFFECTIVENESS_VERIFIED, EFFECTIVENESS_FAILED);

    private final WorkflowDesignerService      designer;
    private final WorkflowRuleResolver         rules;
    private final WorkflowTransitionRepository txRepo;
    private final QmsWorkflowEngine            engine;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final com.qms.module.qms.duty.RecordDuties duties;

    /** FORWARD = what "Approve" does; OPTION = another way on; BACK / REJECT / CANCEL as named. */
    public enum MoveKind { FORWARD, OPTION, BACK, REJECT, CANCEL }

    public record Move(String toStatus, String actionLabel, MoveKind kind,
                       String performedBy, String roleGate, boolean requireEsign) {}

    public record Stage(String status, String source, List<Move> moves,
                        List<WorkflowDesignerService.StageField> fields) {}

    public record CurrentWorkflow(String recordType, String source, Long definitionId, Integer version,
                                  String name, LocalDateTime activatedAt, String activatedByName,
                                  List<String> mainPath, List<Stage> stages) {}

    @Transactional(readOnly = true)
    public CurrentWorkflow current(String recordType) {
        QmsRecordType type = parse(recordType);
        WorkflowDefinition active = designer.activeFor(type.name()).orElse(null);

        List<Stage> stages = new ArrayList<>();
        for (QmsStatus from : statuses(type)) {
            stages.add(new Stage(from.name(), rules.effectiveSource(type, from).name(), moves(type, from),
                    designer.stageFields(active == null ? null : active.getId(), type, from)));
        }

        List<String> path = new ArrayList<>();
        QmsStatus at = DRAFT;
        while (at != null && !path.contains(at.name())) {
            path.add(at.name());
            at = at == CLOSED ? null : rules.primaryApprovalTarget(type, at).orElse(null);
        }

        return new CurrentWorkflow(type.name(), active == null ? "BUILT_IN" : "CUSTOM",
                active == null ? null : active.getId(),
                active == null ? null : active.getVersion(),
                active == null ? null : active.getName(),
                active == null ? null : active.getActivatedAt(),
                active == null ? null : active.getActivatedByName(),
                path, stages);
    }

    /** A move as the record screen shows it; {@code allowed} = the signed-in person may make it. */
    public record ScreenMove(String toStatus, MoveKind kind, String label, String toName, boolean allowed) {}

    /** One stage of the live route, in order. Optional = the main route does not pass through it. */
    public record RouteStage(String status, boolean optional) {}

    /** A stage the record goes to next when {@code setting} is switched on for it. */
    public record OptionalNext(String setting, String toStatus, String label) {}

    /**
     * What a record screen needs to follow the live workflow.
     *
     * @param nextChanged the forward step from this status differs from the built-in one
     * @param optionalNext     stages that come next when switched on for the record, in order
     * @param canReturnToDraft a rejected or reopened record this user may take back to draft
     * @param can         what the signed-in person may do on this record: permission names, EDIT and WITHDRAW
     * @param departments the departments they act for
     * @param duties      what the record still asks for besides the workflow, and dutiesDone what was recorded
     * @param sendBackTo  earlier stages the signed-in user may send this record back to
     */
    public record RecordWorkflow(String source, Integer version, boolean nextChanged,
                                 List<RouteStage> route, List<ScreenMove> moves,
                                 boolean canReopen, boolean canReject,
                                 Set<String> can, Set<Long> departments, List<String> sendBackTo,
                                 List<OptionalNext> optionalNext, boolean canReturnToDraft,
                                 List<WorkflowDesignerService.StageField> fields,
                                 List<com.qms.module.qms.duty.RecordDuties.Duty> duties,
                                 List<com.qms.module.qms.duty.RecordDuties.Fact> dutiesDone) {}

    @Transactional(readOnly = true)
    public RecordWorkflow forRecord(QmsRecord record) {
        QmsRecordType type = record.getRecordType();
        QmsStatus at = record.getStatus();
        CurrentWorkflow live = current(type.name());
        var rights = access.rightsOn(record);

        Set<String> can = new HashSet<>(rights.can());
        if (can.contains("RAISE_CAPA") && duties.liveCapa(record) != null) can.remove("RAISE_CAPA");   // one CAPA per record

        List<ScreenMove> moves = moves(type, at).stream().map(m -> {
            QmsStatus to = QmsStatus.valueOf(m.toStatus());
            return new ScreenMove(m.toStatus(), m.kind(), screenLabel(m.actionLabel(), at, to, m.kind()),
                    to == CLOSED ? "Closed" : NAMES.getOrDefault(to, to.name()),
                    engine.canMove(record, to));
        }).toList();

        Optional<QmsStatus> next    = rules.primaryApprovalTarget(type, at);
        Optional<QmsStatus> builtIn = com.qms.module.qms.common.workflow.WorkflowTransition
                .primaryApprovalTarget(type, at);

        return new RecordWorkflow(live.source(), live.version(), !next.equals(builtIn),
                route(live), moves,
                at == CLOSED && engine.canMove(record, DRAFT),
                engine.canMove(record, REJECTED),
                can, rights.departments(),
                engine.sendBackTargets(record).stream().map(Enum::name).toList(),
                engine.optionalStages(record).stream().map(s -> new OptionalNext(s.setting(), s.status().name(),
                        label(at, s.status(), MoveKind.FORWARD))).toList(),
                (at == REJECTED || at == REOPENED) && engine.canMove(record, DRAFT),
                designer.stageFields(live.definitionId(), type, at),
                duties.open(record), duties.facts(record));
    }

    /** Main route plus the side stages it can go on to, each placed after the stage that leads to it. */
    private static List<RouteStage> route(CurrentWorkflow live) {
        Map<String, List<Move>> byStage = new HashMap<>();
        live.stages().forEach(s -> byStage.put(s.status(), s.moves()));
        List<String> order = new ArrayList<>(live.mainPath());
        for (int i = 0; i < order.size(); i++) {
            String from = order.get(i);
            if (from.equals(CLOSED.name())) continue;
            int at = i;
            for (Move m : byStage.getOrDefault(from, List.of())) {
                if (m.kind() != MoveKind.FORWARD && m.kind() != MoveKind.OPTION) continue;
                if (OFF_ROUTE.contains(QmsStatus.valueOf(m.toStatus())) || order.contains(m.toStatus())) continue;
                order.add(++at, m.toStatus());
            }
        }
        return order.stream().map(s -> new RouteStage(s, !live.mainPath().contains(s))).toList();
    }

    /**
     * The admin's own label, unless it is a generated one that names another
     * step: copying the live flow and changing only the target leaves such a
     * label behind, and a button must not name the wrong stage.
     */
    static String screenLabel(String stored, QmsStatus from, QmsStatus to, MoveKind kind) {
        String generated = label(from, to, kind);
        if (stored == null || stored.isBlank()) return generated;
        String text = stored.trim();
        boolean stale = Arrays.stream(QmsStatus.values()).filter(s -> s != to)
                .anyMatch(s -> Arrays.stream(MoveKind.values())
                        .anyMatch(k -> k != MoveKind.REJECT && k != MoveKind.CANCEL
                                && label(from, s, k).equalsIgnoreCase(text)));
        return stale ? generated : text;
    }

    /** Everything the designer sends when the admin presses Save. id null = a new version. */
    public record DraftRequest(Long id, String recordType, String name, String narrative,
                               List<WorkflowDesignerService.MoveSetting> moves,
                               List<WorkflowDesignerService.FieldSetting> fields) {}

    public record SavedDraft(Long id, String recordType, Integer version, String name, List<String> changes) {
        /** The audit trail reads the id through this. */
        @com.fasterxml.jackson.annotation.JsonIgnore
        public Long getId() { return id; }
    }

    /** One save, one signature: creates the version if it is new and applies every change together. */
    @com.qms.module.audit.annotation.Audited(action = com.qms.common.enums.AuditAction.UPDATE,
             module = com.qms.common.enums.AuditModule.SYSTEM,
             entityType = "WorkflowDefinition", description = "Workflow draft saved")
    @Transactional
    public SavedDraft saveDraft(DraftRequest req) {
        WorkflowDefinition draft = req.id() != null ? designer.get(req.id())
                : draftFromCurrent(WorkflowDefinition.builder().recordType(req.recordType())
                        .name(req.name()).narrative(req.narrative()).build());
        List<String> changes = designer.saveContent(draft.getId(), req.moves(), req.fields());
        return new SavedDraft(draft.getId(), draft.getRecordType(), draft.getVersion(), draft.getName(), changes);
    }

    /** New draft holding a copy of the live workflow. */
    @Transactional
    public WorkflowDefinition draftFromCurrent(WorkflowDefinition req) {
        CurrentWorkflow live = current(req.getRecordType());
        WorkflowDefinition draft = designer.createDraft(req);
        List<WorkflowTransition> rows = new ArrayList<>();
        int order = 0;
        for (Stage stage : live.stages()) {
            for (Move m : stage.moves()) {
                order += 10;
                rows.add(WorkflowTransition.builder()
                        .definitionId(draft.getId())
                        .fromStatus(stage.status()).toStatus(m.toStatus())
                        .actionLabel(m.actionLabel()).roleGate(m.roleGate())
                        .expression(storedExpression(live.recordType(), stage.status(), m.toStatus()))
                        .requireEsign(m.requireEsign()).sortOrder(order)
                        .build());
            }
        }
        txRepo.saveAll(rows);
        if (live.definitionId() != null) designer.copyFields(live.definitionId(), draft.getId());
        return draft;
    }

    // ── Helpers ──

    private String storedExpression(String type, String from, String to) {
        return rules.findStoreTransition(QmsRecordType.valueOf(type), QmsStatus.valueOf(from), QmsStatus.valueOf(to))
                .map(WorkflowTransition::getExpression).orElse(null);
    }

    private static QmsRecordType parse(String recordType) {
        return SUPPORTED.stream().filter(t -> t.name().equals(recordType)).findFirst()
                .orElseThrow(() -> AppException.badRequest("Record type must be one of " + SUPPORTED + "."));
    }

    private static List<QmsStatus> statuses(QmsRecordType type) {
        Set<QmsStatus> used = com.qms.module.qms.common.workflow.WorkflowTransition.statuses(type);
        return QmsStageRules.ORDER.stream().filter(used::contains).toList();
    }

    private List<Move> moves(QmsRecordType type, QmsStatus from) {
        QmsStatus primary = rules.primaryApprovalTarget(type, from).orElse(null);
        return rules.allowedFrom(type, from).stream()
                .map(to -> move(type, from, to, to == primary))
                // The forward move comes first: the engine relies on that order in a stored workflow.
                .sorted(Comparator.comparing(Move::kind)
                        .thenComparing(m -> QmsStageRules.rank(type, QmsStatus.valueOf(m.toStatus()))))
                .toList();
    }

    private Move move(QmsRecordType type, QmsStatus from, QmsStatus to, boolean primary) {
        MoveKind kind = primary ? MoveKind.FORWARD
                : to == CANCELLED ? MoveKind.CANCEL
                : to == REJECTED ? MoveKind.REJECT
                : isBack(type, from, to) ? MoveKind.BACK : MoveKind.OPTION;
        WorkflowTransition stored = rules.findStoreTransition(type, from, to).orElse(null);
        return new Move(to.name(),
                stored == null ? label(from, to, kind) : stored.getActionLabel(),
                kind, performedBy(type, from, to, kind),
                stored == null ? null : stored.getRoleGate(),
                stored == null || stored.isRequireEsign());
    }

    private static boolean isBack(QmsRecordType type, QmsStatus from, QmsStatus to) {
        if (to == DRAFT) return true;
        if (to == REOPENED) return false;
        return QmsStageRules.rank(type, to) < QmsStageRules.rank(type, from);
    }

    private static String label(QmsStatus from, QmsStatus to, MoveKind kind) {
        if (to == CLOSED) return "Close record";
        if (to == REOPENED) return "Reopen";
        if (to == DEVIATION_SPAWNED) return "Hand over to a Deviation";
        String name = NAMES.getOrDefault(to, to.name());
        return switch (kind) {
            case FORWARD -> from == DRAFT ? "Submit for " + name : "Forward to " + name;
            case OPTION  -> "Route to " + name;
            case BACK    -> "Send back to " + name;
            case REJECT  -> "Reject";
            case CANCEL  -> "Cancel";
        };
    }

    /** The permission that makes this move, by the name an admin gives it under. */
    private static String performedBy(QmsRecordType type, QmsStatus from, QmsStatus to, MoveKind kind) {
        if (from == DRAFT || from == REJECTED || from == REOPENED) return "The person who raised it";
        if (QmsStageRules.isReopen(from, to)) return QmsAction.REOPEN.label(type);
        return switch (kind) {
            case FORWARD, OPTION -> QmsStageRules.forward(type, from, to).label(type);
            // Anyone working at the stage may send back or reject, given that permission too.
            case BACK   -> QmsAction.SEND_BACK.label(type);
            case REJECT, CANCEL -> QmsAction.REJECT.label(type);
        };
    }
}
