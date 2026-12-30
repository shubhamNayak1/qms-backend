package com.qms.module.dms.change;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.dms.access.*;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.qms.module.dms.change.ChangeRequest.Kind;
import com.qms.module.dms.change.ChangeRequest.Status;
import com.qms.module.dms.service.DocumentService;
import com.qms.module.user.entity.User;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Requests to create, change or retire a document: raise, assess, decide, carry out, close. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeService {

    private static final Set<Status> RUNNING = EnumSet.of(Status.OPEN, Status.ACCEPTED);

    private final ChangeRequestRepository requests;
    private final ChangeItemRepository    items;
    private final ChangeRules             rules;
    private final DocumentRepository      documents;
    private final DocumentAccessService   access;
    private final DocumentService         documentService;
    private final DmsAccess               permissions;
    private final DmsPeople               people;

    // ── Raise ────────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.DOCUMENT, entityType = "DocumentChangeRequest", captureNewValue = false)
    @Transactional
    public ChangeDtos.View raise(ChangeDtos.Raise req) {
        permissions.require(DmsAction.VIEW, DmsAction.VIEW_ALL);
        Document doc = null;
        String title = req.title() == null ? "" : req.title().trim();
        if (req.kind() == Kind.NEW) {
            if (title.isEmpty()) throw AppException.badRequest("Enter the title of the new document.");
        } else {
            if (req.documentId() == null) throw AppException.badRequest("Choose the document.");
            doc = access.requireReadable(documents.findById(req.documentId()).orElseThrow(() -> AppException.notFound("Document", req.documentId())));
            if (!doc.isEffective()) throw AppException.badRequest("Choose the effective version of the document.");
            if (req.kind() == Kind.RETIRE && !mayAskToRetire(doc)) throw DmsAccess.missing(DmsAction.OBSOLETE, DmsAction.UPDATE);
            title = doc.getTitle();
        }
        ChangeRequest r = rules.raise(req.kind(), doc, title, req.reason(), req.wantedBy());
        audit(r, switch (r.getKind()) { case NEW -> "asks for a new document"; case CHANGE -> "asks to change " + r.getDocNumber(); case RETIRE -> "asks to retire " + r.getDocNumber(); }
                + ". Reason: " + r.getReason());
        return view(r);
    }

    private boolean mayAskToRetire(Document d) {
        return permissions.has(DmsAction.OBSOLETE) || permissions.has(DmsAction.UPDATE) || Objects.equals(Me.id(), d.getOwnerId());
    }

    // ── Read ─────────────────────────────────────────────────

    /** @param show todo, open or closed; anything else gives all */
    public List<ChangeDtos.View> list(String show, String docNumber) {
        List<ChangeRequest> all = docNumber != null ? requests.findByDocNumberOrderByIdDesc(docNumber) : requests.findAllByOrderByIdDesc();
        return views(all).stream().filter(v -> switch (show == null ? "" : show) {
            case "todo" -> v.waitsForMe();
            case "open" -> RUNNING.contains(v.status());
            case "closed" -> !RUNNING.contains(v.status());
            default -> true;
        }).toList();
    }

    /** Running requests that wait for the signed-in person. */
    public List<ChangeDtos.View> toDo() {
        return views(requests.findByStatusIn(RUNNING)).stream().filter(ChangeDtos.View::waitsForMe).toList();
    }

    public ChangeDtos.View get(Long id) { return view(find(id)); }

    // ── Assess ───────────────────────────────────────────────

    /** Answers the areas and adds new ones. Nothing is removed: an area that does not matter is "not affected". */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentChangeRequest", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public ChangeDtos.View assess(Long id, ChangeDtos.Assess req) {
        ChangeRequest r = find(id);
        if (!mayAssess(r)) throw DmsAccess.missing(DmsAction.CHANGE);
        Map<Long, ChangeItem> known = items.findByRequestIdOrderByIdAsc(id).stream().collect(Collectors.toMap(ChangeItem::getId, Function.identity()));
        Set<Long> asked = new HashSet<>();
        List<String> changed = new ArrayList<>();
        for (ChangeDtos.Answer a : req.items()) {
            ChangeItem i = a.id() == null ? ChangeItem.builder().requestId(id).area(text(a.area())).build() : known.get(a.id());
            if (i == null) throw AppException.badRequest("One of the areas belongs to another request.");
            if (i.getArea() == null) throw AppException.badRequest("Name the area you added.");
            boolean yes = Boolean.TRUE.equals(a.affected());
            String action = yes ? text(a.action()) : null;
            Long who = yes ? a.responsibleId() : null;
            LocalDate due = yes ? a.dueOn() : null;
            if (i.getId() != null && Objects.equals(i.getAffected(), a.affected()) && Objects.equals(i.getAction(), action)
                    && Objects.equals(i.getResponsibleId(), who) && Objects.equals(i.getDueOn(), due)) continue;
            if (i.getDoneAt() != null) throw AppException.badRequest("\"" + i.getArea() + "\" is already finished and stays as it is.");
            if (yes && (action == null || who == null || due == null)) {
                throw AppException.badRequest("\"" + i.getArea() + "\" is affected, so enter what must be done, by whom and by when.");
            }
            if (due != null && !due.equals(i.getDueOn()) && due.isBefore(today())) throw AppException.badRequest("The date for \"" + i.getArea() + "\" is in the past.");
            if (who != null && !who.equals(i.getResponsibleId())) {
                User u = people.findActive(who).orElseThrow(() -> AppException.badRequest("Choose an active person for \"" + i.getArea() + "\"."));
                i.setResponsibleName(DmsPeople.nameOf(u));
                asked.add(who);
            }
            if (who == null) i.setResponsibleName(null);
            i.setAffected(a.affected());
            i.setAction(action);
            i.setResponsibleId(who);
            i.setDueOn(due);
            items.save(i);
            changed.add(i.getArea() + ": " + (a.affected() == null ? "not answered" : yes ? action + " (" + i.getResponsibleName() + ", " + due + ")" : "not affected"));
        }
        if (changed.isEmpty()) return view(r);
        if (r.getStatus() == Status.ACCEPTED && !asked.isEmpty()) rules.tell(r, "Action for you", "A document change needs something from you.", null, asked);
        audit(r, "impact assessed. " + String.join("; ", changed));
        return view(r);
    }

    private boolean mayAssess(ChangeRequest r) {
        if (r.getKind() == Kind.RETIRE || !RUNNING.contains(r.getStatus())) return false;
        if (permissions.has(DmsAction.CHANGE)) return true;
        return r.getStatus() == Status.OPEN && (Objects.equals(Me.id(), r.getRequestedById()) || permissions.has(DmsAction.UPDATE)
                || current(r).map(d -> Objects.equals(Me.id(), d.getOwnerId())).orElse(false));
    }

    // ── Decide ───────────────────────────────────────────────

    @Audited(action = AuditAction.APPROVE, module = AuditModule.DOCUMENT, entityType = "DocumentChangeRequest", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public ChangeDtos.View decide(Long id, ChangeDtos.Decide req) {
        ChangeRequest r = find(id);
        permissions.require(ChangeRules.decider(r.getKind()));
        if (r.getStatus() != Status.OPEN) throw AppException.badRequest("This request was already decided.");
        if (Objects.equals(Me.id(), r.getRequestedById())) throw AppException.badRequest("You raised this request, so someone else decides it.");
        String note = text(req.note());
        List<ChangeItem> list = items.findByRequestIdOrderByIdAsc(id);
        if (req.accept()) {
            String problem = acceptProblem(list);
            if (problem != null) throw AppException.badRequest(problem);
        } else if (note == null) throw AppException.badRequest("Write why it is declined.");
        r.setStatus(req.accept() ? Status.ACCEPTED : Status.DECLINED);
        r.setDecidedById(Me.id());
        r.setDecidedByName(Me.name());
        r.setDecidedAt(ZoneIds.nowApp());
        r.setDecisionNote(note);
        requests.save(r);
        rules.tell(r, req.accept() ? "Change accepted" : "Change declined", req.accept() ? "Your change request was accepted." : "Your change request was declined.", note, Set.of(r.getRequestedById()));
        if (req.accept() && r.getKind() == Kind.RETIRE) {
            Document doc = current(r).orElseThrow(() -> AppException.badRequest("This document is no longer effective."));
            documentService.retire(doc.getId(), r.getReason());
            r.setDocumentId(doc.getId());
            rules.close(r, Status.DONE, "The document is obsolete.");
        } else if (req.accept()) {
            Set<Long> asked = list.stream().filter(ChangeItem::open).map(ChangeItem::getResponsibleId).collect(Collectors.toSet());
            if (!asked.isEmpty()) rules.tell(r, "Action for you", "A document change needs something from you.", null, asked);
            Set<Long> writers = current(r).map(d -> Set.of(d.getOwnerId() != null ? d.getOwnerId() : d.getAuthorId())).orElse(Set.of());
            rules.tell(r, "Document to change", "A change to your document was accepted. Upload the new version.", r.getReason(), writers);
        }
        audit(r, (req.accept() ? "accepted" : "declined") + (note == null ? "" : ". " + note));
        return view(r);
    }

    private static String acceptProblem(List<ChangeItem> list) {
        List<String> open = list.stream().filter(i -> i.getAffected() == null).map(ChangeItem::getArea).toList();
        return open.isEmpty() ? null : "First answer whether these are affected: " + String.join(", ", open) + ".";
    }

    // ── Carry out and close ──────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentChangeRequest", captureNewValue = false)
    @Transactional
    public ChangeDtos.View finishItem(Long itemId, ChangeDtos.Note req) {
        ChangeItem i = items.findById(itemId).orElseThrow(() -> AppException.notFound("Action", itemId));
        ChangeRequest r = find(i.getRequestId());
        if (!mayFinish(r, i)) throw AppException.badRequest("Only the responsible person or someone with \"" + DmsAction.CHANGE.label() + "\" can finish an open action of an accepted request.");
        i.setDoneAt(ZoneIds.nowApp());
        i.setDoneByName(Me.name());
        i.setDoneNote(text(req.note()));
        items.save(i);
        audit(r, "action finished: " + i.getAction() + (i.getDoneNote() == null ? "" : ". " + i.getDoneNote()));
        return view(r);
    }

    private boolean mayFinish(ChangeRequest r, ChangeItem i) {
        return r.getStatus() == Status.ACCEPTED && i.open() && (Objects.equals(Me.id(), i.getResponsibleId()) || permissions.has(DmsAction.CHANGE));
    }

    /** Closes an accepted request that needs no (further) version. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentChangeRequest", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public ChangeDtos.View finish(Long id, String note) {
        ChangeRequest r = find(id);
        permissions.require(DmsAction.CHANGE);
        if (r.getStatus() != Status.ACCEPTED) throw AppException.badRequest("Only an accepted request can be closed as done.");
        if (items.findByRequestIdOrderByIdAsc(id).stream().anyMatch(ChangeItem::open)) throw AppException.badRequest("Finish its open actions first.");
        if (version(r).filter(d -> !d.isEffective() && !d.isTerminal()).isPresent()) throw AppException.badRequest("Its new version is still in progress. The request closes by itself when that is effective.");
        rules.close(r, Status.DONE, note.trim());
        audit(r, "closed as done. " + note.trim());
        return view(r);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentChangeRequest", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public ChangeDtos.View cancel(Long id, String reason) {
        ChangeRequest r = find(id);
        if (!mayCancel(r)) throw AppException.badRequest("Only the person who asked, or someone who decides changes, can cancel a request that is not closed.");
        rules.close(r, Status.CANCELLED, reason.trim());
        audit(r, "cancelled. Reason: " + reason.trim());
        return view(r);
    }

    private boolean mayCancel(ChangeRequest r) {
        return RUNNING.contains(r.getStatus()) && (permissions.has(ChangeRules.decider(r.getKind()))
                || (r.getStatus() == Status.OPEN && Objects.equals(Me.id(), r.getRequestedById())));
    }

    // ── Helpers ──────────────────────────────────────────────

    private ChangeRequest find(Long id) {
        ChangeRequest r = requests.findById(id).orElseThrow(() -> AppException.notFound("Change request", id));
        if (views(List.of(r)).isEmpty()) throw AppException.notFound("Change request", id);
        return r;
    }

    private Optional<Document> current(ChangeRequest r) {
        return r.getDocNumber() == null ? Optional.empty() : documents.findCurrentEffectiveByDocNumber(r.getDocNumber());
    }

    private Optional<Document> version(ChangeRequest r) { return r.getDocumentId() == null ? Optional.empty() : documents.findById(r.getDocumentId()); }

    private ChangeDtos.View view(ChangeRequest r) {
        return views(List.of(r)).stream().findFirst().orElseThrow(() -> AppException.notFound("Change request", r.getId()));
    }

    /** The requests this person may see: about documents they can open, their own, and all of them for deciders. */
    private List<ChangeDtos.View> views(List<ChangeRequest> list) {
        if (list.isEmpty()) return List.of();
        Map<Long, List<ChangeItem>> byRequest = items.findByRequestIdInOrderByIdAsc(list.stream().map(ChangeRequest::getId).toList())
                .stream().collect(Collectors.groupingBy(ChangeItem::getRequestId));
        DocumentAccessService.Viewer viewer = access.currentViewer();
        Map<String, List<Document>> families = documents.findByDocNumberInAndIsDeletedFalse(list.stream().map(ChangeRequest::getDocNumber).filter(Objects::nonNull)
                .collect(Collectors.toSet())).stream().collect(Collectors.groupingBy(Document::getDocNumber));
        Long me = Me.id();
        List<ChangeDtos.View> out = new ArrayList<>();
        for (ChangeRequest r : list) {
            List<ChangeItem> mine = byRequest.getOrDefault(r.getId(), List.of());
            List<Document> family = r.getDocNumber() == null ? List.of() : families.getOrDefault(r.getDocNumber(), List.of());
            boolean decider = permissions.has(ChangeRules.decider(r.getKind()));
            boolean involved = Objects.equals(me, r.getRequestedById()) || mine.stream().anyMatch(i -> Objects.equals(me, i.getResponsibleId()));
            boolean open = family.isEmpty() ? decider || permissions.has(DmsAction.VIEW_ALL) : family.stream().anyMatch(d -> DocumentAccessService.canRead(d, viewer));
            if (involved || open) out.add(view(r, mine, family, decider, me));
        }
        return out;
    }

    private ChangeDtos.View view(ChangeRequest r, List<ChangeItem> list, List<Document> family, boolean decider, Long me) {
        LocalDate today = today();
        boolean requester = Objects.equals(me, r.getRequestedById());
        Document now = family.stream().filter(Document::isEffective).findFirst().orElse(null);
        Document version = family.stream().filter(d -> d.getId().equals(r.getDocumentId())).findFirst().orElse(null);
        List<ChangeItem> open = list.stream().filter(ChangeItem::open).toList();
        String problem = r.getStatus() == Status.OPEN ? acceptProblem(list) : null;
        Set<String> can = new LinkedHashSet<>();
        if (r.getStatus() == Status.OPEN && decider && !requester) can.add("decide");
        if (mayAssess(r)) can.add("assess");
        boolean toUpload = r.getStatus() == Status.ACCEPTED && r.getKind() != Kind.RETIRE && (version == null || version.getStatus() == com.qms.module.dms.enums.DocumentStatus.WITHDRAWN);
        if (toUpload && permissions.has(DmsAction.UPLOAD)) can.add("upload");
        if (r.getStatus() == Status.ACCEPTED && permissions.has(DmsAction.CHANGE) && open.isEmpty()
                && (version == null || version.isEffective() || version.isTerminal())) can.add("finish");
        if (mayCancel(r)) can.add("cancel");
        boolean owner = now != null && Objects.equals(me, now.getOwnerId() != null ? now.getOwnerId() : now.getAuthorId());
        boolean waits = can.contains("decide") || (r.getStatus() == Status.ACCEPTED && open.stream().anyMatch(i -> Objects.equals(me, i.getResponsibleId())))
                || (toUpload && (owner || (r.getKind() == Kind.NEW && requester)));
        return new ChangeDtos.View(r.getId(), r.getNumber(), r.getKind(), r.getStatus(), r.getDocNumber(), now == null ? null : now.getId(), r.getTitle(), r.getReason(),
                r.getWantedBy(), r.getDocumentId(), version == null ? null : version.getVersion(), version == null ? null : version.getStatus().name(),
                r.getRequestedById(), r.getRequestedByName(), r.getRequestedAt(), r.getDecidedByName(), r.getDecidedAt(), r.getDecisionNote(),
                r.getClosedByName(), r.getClosedAt(), r.getClosingNote(), open.size(),
                RUNNING.contains(r.getStatus()) && (r.getStatus() == Status.ACCEPTED && open.stream().anyMatch(i -> i.getDueOn().isBefore(today))
                        || r.getWantedBy() != null && r.getWantedBy().isBefore(today)),
                waits, problem, can,
                list.stream().map(i -> new ChangeDtos.Item(i.getId(), i.getArea(), i.getAffected(), i.getAction(), i.getResponsibleId(), i.getResponsibleName(), i.getDueOn(),
                        i.open() && i.getDueOn().isBefore(today), i.getDoneAt(), i.getDoneByName(), i.getDoneNote(), mayFinish(r, i))).toList());
    }

    private static void audit(ChangeRequest r, String text) {
        AuditContextHolder.set(AuditContext.builder().entityId(r.getId()).description(r.getNumber() + " " + text).build());
    }

    private static LocalDate today() { return LocalDate.now(ZoneIds.app()); }

    private static String text(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
