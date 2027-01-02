package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.repository.QmsDepartmentAttachmentRepository;
import com.qms.module.qms.common.repository.QmsDepartmentCommentRepository;
import com.qms.module.user.delegation.entity.UserDelegation;
import com.qms.module.user.delegation.repository.UserDelegationRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The one place that decides who may do what on a QMS record. A right always
 * comes from a permission an admin can give or take away (Admin > Permissions);
 * the record's department, raiser and stage then limit where it applies.
 */
@Component
@RequiredArgsConstructor
public class QmsAccess {

    private final OrgSecurityService                orgSecurity;
    private final DepartmentRepository              departments;
    private final QmsDepartmentCommentRepository    comments;
    private final QmsDepartmentAttachmentRepository files;
    private final UserDelegationRepository          delegations;
    private final com.qms.module.qms.investigation.InvestigationRepository investigations;
    private final com.qms.module.qms.common.repository.QmsCapaAssessmentRepository checks;
    private final com.qms.module.qms.transfer.repository.RecordTransferLineRepository handovers;

    /** The signed-in person; read once and reuse when checking many records. */
    public QmsActor me() {
        User u = orgSecurity.currentUser().orElse(null);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Set<String> granted = auth == null ? Set.of() : auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
        return actorOf(u, granted, orgSecurity.isSuperAdmin() || (u != null && Boolean.TRUE.equals(u.getIsSystem())));
    }

    /** Anyone as the rules see them, for example to find out whom a record waits for. */
    public QmsActor actorOf(User u, Set<String> granted, boolean system) {
        Set<Long> headed = new HashSet<>();
        if (u != null) departments.findAllByHodUserIdAndIsDeletedFalse(u.getId()).forEach(d -> headed.add(d.getId()));
        Set<Long> all = new HashSet<>(headed);
        if (u != null && u.getDepartmentId() != null) all.add(u.getDepartmentId());
        if (u != null) all.addAll(standsInFor(u.getId()));
        return new QmsActor(u == null ? null : u.getId(), all, headed, granted, system);
    }

    /**
     * Departments whose head is away and handed the approvals to this person. Only the
     * department comes with it: each step still needs the person's own permission.
     */
    private Set<Long> standsInFor(Long me) {
        return delegations.findAllByDelegateIdAndIsDeletedFalseOrderByStartAtDesc(me).stream()
                .filter(UserDelegation::coversApprovalsNow)
                .flatMap(d -> departments.findAllByHodUserIdAndIsDeletedFalse(d.getGrantorId()).stream())
                .map(d -> d.getId()).collect(Collectors.toSet());
    }

    // ── Permission alone ──────────────────────────────────────

    public boolean has(QmsRecordType type, QmsAction action) { return me().has(type, action); }

    public void require(QmsRecordType type, QmsAction action) {
        if (!has(type, action)) throw missing(type, action);
    }

    /** Reading lists out of the system is open to the system administrator as well. */
    public void requireExport(String recordType) {
        QmsRecordType type = parse(recordType);
        QmsActor me = me();
        if (!me.systemAccount() && !me.has(type, QmsAction.EXPORT)) throw missing(type, QmsAction.EXPORT);
    }

    public static AppException missing(QmsRecordType type, QmsAction... anyOf) {
        String names = Arrays.stream(anyOf).filter(a -> a.existsFor(type))
                .map(a -> "\"" + a.label(type) + "\"").distinct().collect(Collectors.joining(" or "));
        return AppException.forbidden("You need the permission " + names
                + " for this. An admin can give it in Admin > Permissions.");
    }

    /** Whether the person may see quality records at all, of any kind. */
    public boolean seesAny() {
        QmsActor me = me();
        return me.systemAccount() || QmsAction.recordTypes().stream().anyMatch(t -> me.has(t, QmsAction.VIEW));
    }

    // ── Seeing a record ───────────────────────────────────────

    public boolean canView(QmsRecord r) { return canView(me(), r); }

    /** {@link #canView} for many records: the person is read once. */
    public Predicate<QmsRecord> viewer() {
        QmsActor me = me();
        return r -> canView(me, r);
    }

    private boolean canView(QmsActor me, QmsRecord r) {
        QmsRecordType type = r.getRecordType();
        if (me.systemAccount()) return true;
        if (!me.has(type, QmsAction.VIEW)) return false;
        return isOwn(me, r) || me.seesAll(type)
                || (me.seesDepartment(type) && me.inDepartment(r.getDepartmentId()))
                || (me.has(type, QmsAction.DEPT_COMMENT) && me.inAnyOf(commentDepartments(r, false)))
                || (me.has(type, QmsAction.DEPT_ATTACHMENT_UPLOAD) && me.inAnyOf(fileDepartments(r)))
                || (me.id() != null && investigations.isMember(type, r.getId(), me.id()));
    }

    public void requireView(QmsRecord r) {
        QmsActor me = me();
        if (canView(me, r)) return;
        if (!me.has(r.getRecordType(), QmsAction.VIEW)) throw missing(r.getRecordType(), QmsAction.VIEW);
        throw AppException.forbidden("Your permissions cover records you raised and the departments you work for. This record is not one of them.");
    }

    // ── Working on a record ───────────────────────────────────

    /** The person who raised the record, or whoever it was handed over to. */
    public boolean isRaiser(QmsRecord r) { return isRaiser(me(), r); }

    private static boolean isOwn(QmsActor me, QmsRecord r) {
        return me.id() != null && (me.id().equals(r.getRaisedById()) || me.id().equals(r.getAssignedToId()));
    }

    private static boolean isRaiser(QmsActor me, QmsRecord r) {
        // Records from before the raiser was stored: their department head.
        return isOwn(me, r) || (r.getRaisedById() == null && r.getDepartmentId() != null
                && me.headed().contains(r.getDepartmentId()));
    }

    /** A permission that works on any record the person can see. */
    public void requireOn(QmsRecord r, QmsAction action) {
        QmsActor me = me();
        if (!me.has(r.getRecordType(), action)) throw missing(r.getRecordType(), action);
        if (!canView(me, r)) requireView(r);
    }

    /** Raising a CAPA from this record: once it is handed in and until it is finished. */
    public void requireMayRaiseCapa(QmsRecord r) {
        requireOn(r, QmsAction.RAISE_CAPA);
        if (!takesCapa(r.getStatus())) {
            throw AppException.badRequest("A CAPA is raised from a record that is handed in and not finished yet.");
        }
    }

    private static boolean takesCapa(QmsStatus at) { return at != QmsStatus.DRAFT && !isFinished(at); }

    /** A permission that works on records of the person's own department. */
    public void requireInDepartment(QmsRecordType type, QmsAction action, Long departmentId) {
        QmsActor me = me();
        if (!me.has(type, action)) throw missing(type, action);
        if (!me.inDepartment(departmentId)) {
            throw AppException.forbidden("This belongs to another department, so you can't do it.");
        }
    }

    /** Extension decisions: the department's own, or every record for QA. */
    public boolean canDecideExtension(QmsRecord r, QmsAction approval) {
        QmsActor me = me();
        return me.has(r.getRecordType(), approval)
                && (approval.reach() == QmsAction.Reach.ALL || me.inDepartment(r.getDepartmentId())
                    || me.seesAll(r.getRecordType()));
    }

    private static boolean isWithRaiser(QmsStatus at) {
        return at == QmsStatus.DRAFT || at == QmsStatus.REJECTED || at == QmsStatus.REOPENED;
    }

    /** The record's fields: the raiser's while it is with them, afterwards the people at the current stage. */
    public void requireEdit(QmsRecord r) {
        QmsRecordType type = r.getRecordType();
        QmsActor me = me();
        if (isWithRaiser(r.getStatus())) {
            if (!isRaiser(me, r)) {
                throw AppException.forbidden("Only the person who raised this record can edit it at this stage.");
            }
            if (!me.has(type, QmsAction.CREATE)) throw missing(type, QmsAction.CREATE);
            return;
        }
        requireAtStage(me, r);
    }

    private Set<QmsAction> requireAtStage(QmsActor me, QmsRecord r) {
        QmsRecordType type = r.getRecordType();
        Set<QmsAction> held = heldNow(me, r);
        if (!held.isEmpty()) return held;
        Set<QmsAction> needed = QmsStageRules.holders(type, r.getStatus());
        if (needed.isEmpty()) throw AppException.forbidden("Nobody can do this while the record is " + r.getStatus() + ".");
        if (needed.stream().anyMatch(a -> me.has(type, a))) {
            throw AppException.forbidden("Your permission covers your own department, and this record belongs to another one.");
        }
        throw missing(type, needed.toArray(QmsAction[]::new));
    }

    private Set<QmsAction> heldNow(QmsActor me, QmsRecord r) {
        Set<Long> asked = r.getStatus() == QmsStatus.PENDING_DEPT_COMMENT && me.has(r.getRecordType(), QmsAction.DEPT_COMMENT)
                ? commentDepartments(r, true) : Set.of();
        return me.holdsAt(r.getRecordType(), r.getStatus(), r.getDepartmentId(), asked);
    }

    /** May the person make this move? Throws the reason when they may not. */
    public void requireMove(QmsRecord r, QmsStatus to, QmsStageRules.Move move) {
        QmsRecordType type = r.getRecordType();
        QmsStatus from = r.getStatus();
        QmsActor me = me();
        switch (move) {
            case FORWARD -> {
                QmsAction needed = QmsStageRules.forward(type, from, to);
                if (!me.has(type, needed)) throw missing(type, needed);
                if (from == QmsStatus.DRAFT && !isRaiser(me, r)) {
                    throw AppException.forbidden("Only the person who raised this record can submit it.");
                }
                if (needed.reach() == QmsAction.Reach.DEPARTMENT && !me.inDepartment(r.getDepartmentId())) {
                    throw AppException.forbidden("Your permission covers your own department, and this record belongs to another one.");
                }
                if (QmsStageRules.isIndependent(needed)) requireNotOwn(me, r);
            }
            case BACK -> {
                requireAtStage(me, r);
                if (!me.has(type, QmsAction.SEND_BACK)) throw missing(type, QmsAction.SEND_BACK);
            }
            case REJECT -> {
                Set<QmsAction> held = r.getStatus() == QmsStatus.EFFECTIVENESS_REVIEW
                        && me.has(type, QmsAction.QA_EFFECTIVENESS_REVIEW)
                        ? EnumSet.of(QmsAction.QA_EFFECTIVENESS_REVIEW) : requireAtStage(me, r);
                if (!me.has(type, QmsAction.REJECT)) throw missing(type, QmsAction.REJECT);
                if (held.stream().allMatch(QmsStageRules::isIndependent)) requireNotOwn(me, r);
            }
            case CANCEL -> {
                // Raised by mistake: the raiser may still cancel until the peer review is done.
                if ((isWithRaiser(from) || from == QmsStatus.PENDING_REVIEW) && isRaiser(me, r) && me.has(type, QmsAction.CREATE)) return;
                if (isWithRaiser(from)) {
                    throw AppException.forbidden("Only the person who raised this record can cancel it at this stage.");
                }
                requireAtStage(me, r);
                if (!me.has(type, QmsAction.REJECT)) throw missing(type, QmsAction.REJECT);
            }
            case REOPEN -> {
                if (!me.has(type, QmsAction.REOPEN)) throw missing(type, QmsAction.REOPEN);
            }
            case REWORK -> {
                if (!isRaiser(me, r)) {
                    throw AppException.forbidden("Only the person who raised this record can return it to draft.");
                }
                if (!me.has(type, QmsAction.RETURN_TO_DRAFT)) throw missing(type, QmsAction.RETURN_TO_DRAFT);
            }
        }
    }

    /** Taking back your own record before QA has it. */
    public void requireWithdraw(QmsRecord r) {
        QmsActor me = me();
        if (!isRaiser(me, r)) throw AppException.forbidden("Only the original raiser can withdraw this record.");
        if (!me.has(r.getRecordType(), QmsAction.SUBMIT)) throw missing(r.getRecordType(), QmsAction.SUBMIT);
    }

    private void requireNotOwn(QmsActor me, QmsRecord r) {
        if (me.id() != null && me.id().equals(r.getRaisedById())) {
            throw AppException.forbidden(
                    "You raised this record, so a different user must complete this review or approval step.");
        }
        if (me.id() != null && me.id().equals(r.getAssignedToId())) {
            throw AppException.forbidden(
                    "You are responsible for this record, so a different user must complete this review or approval step.");
        }
        if (me.id() != null && handovers.workedOnBefore(r.getRecordType().name(), r.getId()).contains(me.id())) {
            throw AppException.forbidden(
                    "You worked on this record before it was transferred, so a different user must complete this review or approval step.");
        }
    }

    // ── What the record screen may offer ──────────────────────

    /** The person's rights on one record, as the record screen needs them. */
    public record Rights(Set<String> can, Set<Long> departments) {}

    /** Permissions that work on this record now, plus EDIT, WITHDRAW and CANCEL. */
    public Rights rightsOn(QmsRecord r) {
        QmsActor me = me();
        QmsRecordType type = r.getRecordType();
        Set<String> can = new HashSet<>();
        boolean edit = !isFinished(r.getStatus()) && allowed(() -> requireEdit(r));
        for (QmsAction a : QmsAction.values()) {
            if (!me.has(type, a)) continue;
            boolean ok = switch (a) {
                case LINE_ITEMS -> edit;
                case CHANGE_CATEGORY, EXTENSION_REQUEST -> !r.isTerminal();
                case RAISE_CAPA -> takesCapa(r.getStatus());
                case DEPT_EFFECTIVENESS_SUBMIT -> me.inDepartment(r.getDepartmentId());
                default -> true;
            };
            if (ok) can.add(a.name());
        }
        if (edit) can.add("EDIT");
        if (!isFinished(r.getStatus()) && allowed(() -> requireMove(r, QmsStatus.CANCELLED, QmsStageRules.Move.CANCEL))) can.add("CANCEL");
        if ((r.getStatus() == QmsStatus.PENDING_REVIEW || r.getStatus() == QmsStatus.PENDING_HOD)
                && allowed(() -> requireWithdraw(r))) can.add("WITHDRAW");
        return new Rights(can, me.departments());
    }

    public static boolean isFinished(QmsStatus at) {
        return at == QmsStatus.CLOSED || at == QmsStatus.CANCELLED || at == QmsStatus.DEVIATION_SPAWNED
                || at.name().startsWith("EFFECTIVENESS_");
    }

    private static boolean allowed(Runnable check) {
        try { check.run(); return true; } catch (AppException refused) { return false; }
    }

    // ── Departments asked for something ───────────────────────

    private Set<Long> commentDepartments(QmsRecord r, boolean openOnly) {
        Set<Long> ids = comments.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(r.getRecordType(), r.getId())
                .stream().filter(c -> !openOnly || "PENDING".equalsIgnoreCase(c.getStatus()))
                .map(c -> c.getDepartmentId()).collect(Collectors.toCollection(HashSet::new));
        if (r.getCommentingDepartmentId() != null) ids.add(r.getCommentingDepartmentId());
        return ids;
    }

    private Set<Long> fileDepartments(QmsRecord r) {
        return files.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(r.getRecordType(), r.getId())
                .stream().map(f -> f.getDepartmentId()).collect(Collectors.toSet());
    }

    /** Departments that still owe something, per record, read once for a whole list. */
    public record OpenWork(Map<String, Set<Long>> comments, Map<String, Set<Long>> files, Set<Long> capasToCheck,
                           Map<String, Set<Long>> workers) {
        /** People who worked on it before it was transferred. */
        public Set<Long> workersOn(QmsRecordType t, Long id) { return workers.getOrDefault(t + ":" + id, Set.of()); }
        /** Between two effectiveness checks a CAPA waits for nobody. */
        public boolean restsUntilCheck(QmsRecordType t, QmsStatus at, Long id) {
            return t == QmsRecordType.CAPA && at == QmsStatus.EFFECTIVENESS_PENDING && !capasToCheck.contains(id);
        }
        public Set<Long> commentsOn(QmsRecordType t, Long id) { return comments.getOrDefault(t + ":" + id, Set.of()); }
        public Set<Long> filesOn(QmsRecordType t, Long id)    { return files.getOrDefault(t + ":" + id, Set.of()); }
    }

    public OpenWork openWork() {
        Map<String, Set<Long>> c = new HashMap<>(), f = new HashMap<>();
        comments.findAllByStatusAndIsDeletedFalse("PENDING").forEach(x ->
                c.computeIfAbsent(x.getRecordType() + ":" + x.getRecordId(), k -> new HashSet<>()).add(x.getDepartmentId()));
        files.findAllByStatusNotAndIsDeletedFalse("APPROVED").forEach(x ->
                f.computeIfAbsent(x.getRecordType() + ":" + x.getRecordId(), k -> new HashSet<>()).add(x.getDepartmentId()));
        Map<String, Set<Long>> w = new HashMap<>();
        handovers.allWorkedOnBefore().forEach(x -> w.computeIfAbsent(x.getRecordType() + ":" + x.getRecordId(), k -> new HashSet<>()).add(x.getUserId()));
        return new OpenWork(c, f, checks.findCapasToCheck(java.time.LocalDate.now(com.qms.common.util.ZoneIds.app())), w);
    }

    /** Reads a record type from a URL part such as "change-control", "change-controls" or "CHANGE_CONTROL"; null if it is none. */
    public static QmsRecordType typeOf(String slug) {
        if (slug == null) return null;
        return switch (slug.toLowerCase().replace('_', '-')) {
            case "capa"                                          -> QmsRecordType.CAPA;
            case "deviation", "deviations"                       -> QmsRecordType.DEVIATION;
            case "incident", "incidents"                         -> QmsRecordType.INCIDENT;
            case "complaint", "complaints", "market-complaint"   -> QmsRecordType.MARKET_COMPLAINT;
            case "change-control", "change-controls"             -> QmsRecordType.CHANGE_CONTROL;
            default -> null;
        };
    }

    public boolean handles(String slug) { return typeOf(slug) != null; }

    private static QmsRecordType parse(String slug) {
        QmsRecordType t = typeOf(slug);
        if (t == null) throw AppException.badRequest("Unknown recordType: " + slug);
        return t;
    }
}
