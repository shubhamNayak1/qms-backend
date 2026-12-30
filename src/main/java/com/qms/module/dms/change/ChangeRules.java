package com.qms.module.dms.change;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.*;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.change.ChangeRequest.Kind;
import com.qms.module.dms.change.ChangeRequest.Status;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** How change requests and documents act on each other. */
@Component
@RequiredArgsConstructor
public class ChangeRules {

    private static final List<String> AREAS = List.of("Training of the people who use it", "Forms, templates and other documents",
            "Equipment and computer systems", "Validation and qualification", "Products, batches and stock", "Filings with authorities");

    private final ChangeRequestRepository   requests;
    private final ChangeItemRepository      items;
    private final ChangeStepRepository      steps;
    private final DmsPeople                 people;
    private final ApplicationEventPublisher events;

    static DmsAction decider(Kind kind) { return kind == Kind.RETIRE ? DmsAction.OBSOLETE : DmsAction.CHANGE; }

    /** Everyone who may decide, except the person who asked. */
    private Set<Long> deciders(Kind kind, Long requester) {
        return people.allowedTo(decider(kind)).stream().map(User::getId).filter(id -> !id.equals(requester)).collect(Collectors.toSet());
    }

    public ChangeRequest raise(Kind kind, Document doc, String title, String reason, LocalDate wantedBy) {
        if (wantedBy != null && wantedBy.isBefore(LocalDate.now(ZoneIds.app()))) throw AppException.badRequest("The date it is needed by is in the past.");
        if (kind == Kind.RETIRE && requests.findByDocNumberOrderByIdDesc(doc.getDocNumber()).stream().anyMatch(r -> r.getKind() == kind && r.undecided())) {
            throw AppException.badRequest("Someone already asked to retire this document. The request waits for a decision.");
        }
        Set<Long> deciders = deciders(kind, Me.id());
        if (deciders.isEmpty()) {
            throw AppException.badRequest("Nobody else has the permission \"" + decider(kind).label() + "\", so nobody could decide this. Ask an admin to give it to someone.");
        }
        ChangeRequest r = requests.save(ChangeRequest.builder().number(nextNumber()).kind(kind).status(Status.OPEN)
                .docNumber(doc == null ? null : doc.getDocNumber()).title(title).reason(reason.trim()).wantedBy(wantedBy)
                .requestedById(Me.id()).requestedByName(Me.name()).requestedAt(ZoneIds.nowApp()).build());
        if (kind != Kind.RETIRE) AREAS.forEach(a -> items.save(ChangeItem.builder().requestId(r.getId()).area(a).build()));
        step(r, "ASKED", null);
        tell(r, "Document change to decide", r.getRequestedByName() + (kind == Kind.NEW ? " asks for a new document."
                : kind == Kind.CHANGE ? " asks to change a document." : " asks to retire a document."), r.getReason(), deciders);
        return r;
    }

    void step(ChangeRequest r, String action, String note) {
        steps.save(ChangeStep.builder().requestId(r.getId()).action(action).note(note).byId(Me.id()).byName(Me.name()).at(ZoneIds.nowApp()).build());
    }

    void tellDeciders(ChangeRequest r, String message, String note) {
        tell(r, "Document change to decide", message, note, deciders(r.getKind(), r.getRequestedById()));
    }

    /** Called daily: the date a request was put off to has come. */
    @org.springframework.transaction.annotation.Transactional
    public void resumeDeferred() {
        for (ChangeRequest r : requests.findByStatusAndDeferredUntilLessThanEqual(Status.DEFERRED, LocalDate.now(ZoneIds.app()))) {
            r.setStatus(Status.OPEN);
            r.setDeferredUntil(null);
            requests.save(r);
            step(r, "RESUMED", null);
            tellDeciders(r, "A request that was put off waits for a decision again.", r.getReason());
        }
    }

    private String nextNumber() {
        requests.waitForNumber();
        String start = "DCR-" + LocalDate.now(ZoneIds.app()).getYear() + "-";
        long last = requests.findNumbersStartingWith(start).stream().map(n -> n.substring(start.length()))
                .filter(n -> n.matches("\\d{1,9}")).mapToLong(Long::parseLong).max().orElse(0);
        return start + String.format("%04d", last + 1);
    }

    /**
     * Ties a new version to the accepted requests it carries out.
     * @param ids the chosen ones; null means every accepted request for this document
     */
    public void carryOut(Document doc, List<Long> ids, boolean needed) {
        List<ChangeRequest> chosen = ids == null
                ? requests.findByDocNumberOrderByIdDesc(doc.getDocNumber()).stream().filter(r -> r.getKind() == Kind.CHANGE && r.getStatus() == Status.ACCEPTED).toList()
                : requests.findAllById(ids);
        for (ChangeRequest r : chosen) {
            if (r.getStatus() != Status.ACCEPTED || r.getKind() == Kind.RETIRE
                    || (r.getDocNumber() != null && !r.getDocNumber().equals(doc.getDocNumber()))) {
                throw AppException.badRequest(r.getNumber() + " is not an accepted request for this document.");
            }
        }
        if (needed && chosen.isEmpty()) {
            throw AppException.badRequest("This document type needs an accepted change request first. Raise one under Documents > Changes.");
        }
        chosen.forEach(r -> {
            r.setDocNumber(doc.getDocNumber());
            r.setDocumentId(doc.getId());
            requests.save(r);
        });
    }

    /** Why this version has to wait, or null. */
    public String releaseProblem(Document doc) {
        List<String> open = requests.findByDocumentIdAndStatus(doc.getId(), Status.ACCEPTED).stream()
                .flatMap(r -> items.findByRequestIdOrderByIdAsc(r.getId()).stream().filter(ChangeItem::open).map(i -> r.getNumber() + ": " + i.getAction())).toList();
        return open.isEmpty() ? null : "These actions must be finished first. " + String.join("; ", open) + ".";
    }

    /** The version is in use, so its requests are done. After an emergency release their open actions still count. */
    public void wentLive(Document doc) {
        for (ChangeRequest r : requests.findByDocumentIdAndStatus(doc.getId(), Status.ACCEPTED)) {
            if (items.findByRequestIdOrderByIdAsc(r.getId()).stream().noneMatch(ChangeItem::open)) {
                close(r, Status.DONE, "Version " + doc.getVersion() + " is effective.");
            }
        }
    }

    void close(ChangeRequest r, Status status, String note) {
        r.setStatus(status);
        r.setClosedAt(ZoneIds.nowApp());
        r.setClosedByName(Me.name());
        r.setClosingNote(note);
        requests.save(r);
        step(r, status.name(), note);
        tell(r, status == Status.DONE ? "Change done" : "Change request cancelled", status == Status.DONE ? "The change you asked for is done." : "A change request was cancelled.",
                note, Set.of(r.getRequestedById()));
    }

    void tell(ChangeRequest r, String headline, String message, String note, Set<Long> to) {
        events.publishEvent(new ChangeEvent(r.getId(), r.getNumber(), r.getTitle(), headline, message, note, to, Me.id()));
    }
}
