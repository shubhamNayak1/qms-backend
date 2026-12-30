package com.qms.module.dms.relation;

import java.time.LocalDateTime;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import com.qms.module.dms.change.ChangeRules;
import com.qms.module.dms.change.ChangeRequest;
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

import com.qms.module.dms.relation.DocumentRelation.Kind;
import jakarta.validation.constraints.NotNull;

import java.util.*;

/** What a document belongs to, uses or refers to, and what depends on it. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RelationService {

    private final DocumentRelationRepository relations;
    private final DocumentRepository         documents;
    private final DocumentAccessService      access;
    private final DmsAccess                  permissions;
    private final RelationCheckRepository    checks;
    private final ChangeRules                changes;

    public record Add(@NotNull(message = "Choose the document") Long otherId, @NotNull(message = "Choose the relation") Kind kind) {}

    /** @param incoming the other document points at this one, so it depends on it
     *  @param id of the version to open; null when this person can't open the other document */
    public record View(Long relationId, Kind kind, boolean incoming, Long id, String docNumber, String title, String version, String status, boolean mayEnd) {}

    public List<View> of(Long documentId) {
        Document doc = readable(documentId);
        boolean mayWork = mayWork(doc);
        return relations.findActiveOf(doc.getDocNumber()).stream().map(r -> {
            boolean incoming = r.getOtherNumber().equals(doc.getDocNumber());
            List<Document> versions = documents.findAllVersionsByDocNumber(incoming ? r.getDocNumber() : r.getOtherNumber());
            Document other = versions.stream().filter(d -> d.isEffective() && access.canRead(d)).findFirst()
                    .or(() -> versions.stream().filter(access::canRead).findFirst()).orElse(null);
            String number = incoming ? r.getDocNumber() : r.getOtherNumber();
            return other == null ? new View(r.getId(), r.getKind(), incoming, null, number, "Protected document", null, null, mayWork)
                    : new View(r.getId(), r.getKind(), incoming, other.getId(), number, other.getTitle(), other.getVersion(), other.getStatus().name(), mayWork);
        }).toList();
    }

    /** @param what happened to the other document, for example "version 2.0 is effective" */
    public record CheckView(Long id, String otherNumber, Long otherId, String what, LocalDateTime since, Boolean changeNeeded, String note, String checkedByName, LocalDateTime checkedAt) {}

    public record Checked(@NotNull(message = "Say whether this document must change") Boolean changeNeeded,
                          @NotBlank(message = "Write what you checked") @Size(max = 1000) String note) {}

    /** Times a document this one depends on changed, newest first. */
    public List<CheckView> checksOf(Long documentId) {
        return checks.findByDocNumberOrderByIdDesc(readable(documentId).getDocNumber()).stream().map(c -> new CheckView(c.getId(), c.getOtherNumber(),
                documents.findAllVersionsByDocNumber(c.getOtherNumber()).stream().filter(access::canRead).min(Comparator.comparing(d -> !d.isEffective())).map(Document::getId).orElse(null),
                c.getWhat(), c.getSince(), c.getChangeNeeded(), c.getNote(), c.getCheckedByName(), c.getCheckedAt())).toList();
    }

    public boolean mayCheck(Long documentId) { return mayCheck(readable(documentId)); }

    private boolean mayCheck(Document d) { return !d.isTerminal() && (Objects.equals(Me.id(), d.getOwnerId()) || permissions.mayWork(d)); }

    /** The owner looked at the change of the other document. Needing a change raises a request. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public List<CheckView> check(Long documentId, Long checkId, Checked req) {
        Document doc = readable(documentId);
        if (!mayCheck(doc)) throw DmsAccess.missing(DmsAction.UPDATE);
        RelationCheck c = checks.findById(checkId).filter(x -> x.getDocNumber().equals(doc.getDocNumber())).orElseThrow(() -> AppException.notFound("Check", checkId));
        if (c.getCheckedAt() != null) throw AppException.badRequest("This was already checked by " + c.getCheckedByName() + ".");
        String request = "";
        if (req.changeNeeded() && doc.isEffective()) {
            ChangeRequest r = changes.raise(ChangeRequest.Kind.CHANGE, doc, doc.getTitle(), c.getOtherNumber() + ", " + c.getWhat() + ": " + req.note().trim(), null);
            r.setCategory(ChangeRequest.Category.OTHER);
            request = ". Request " + r.getNumber() + " raised";
        }
        c.setChangeNeeded(req.changeNeeded());
        c.setNote(req.note().trim());
        c.setCheckedByName(Me.name());
        c.setCheckedAt(ZoneIds.nowApp());
        checks.saveAndFlush(c);
        audit(documentId, "Checked after a change of " + c.getOtherNumber() + " (" + c.getWhat() + "): " + (req.changeNeeded() ? "change needed" : "no change needed") + ". " + req.note().trim() + request);
        return checksOf(documentId);
    }

    public boolean mayRelate(Long documentId) { return mayWork(readable(documentId)); }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public List<View> add(Long documentId, Add req) {
        Document doc = readable(documentId), other = readable(req.otherId());
        requireWork(doc);
        if (doc.getDocNumber().equals(other.getDocNumber())) throw AppException.badRequest("Choose another document.");
        List<DocumentRelation> now = relations.findActiveOf(doc.getDocNumber());
        if (now.stream().anyMatch(r -> r.getKind() == req.kind() && Set.of(r.getDocNumber(), r.getOtherNumber()).equals(Set.of(doc.getDocNumber(), other.getDocNumber())))) {
            throw AppException.badRequest("These documents are already related this way.");
        }
        if (req.kind() == Kind.PARENT) {
            if (now.stream().anyMatch(r -> r.getKind() == Kind.PARENT && r.getDocNumber().equals(doc.getDocNumber()))) throw AppException.badRequest("This document already belongs under another one. End that relation first.");
            Set<String> seen = new HashSet<>();
            for (String up = other.getDocNumber(); up != null && seen.add(up); up = parentOf(up)) {
                if (up.equals(doc.getDocNumber())) throw AppException.badRequest("That document already belongs under this one.");
            }
        }
        relations.save(DocumentRelation.builder().docNumber(doc.getDocNumber()).kind(req.kind()).otherNumber(other.getDocNumber())
                .addedByName(Me.name()).addedAt(ZoneIds.nowApp()).build());
        audit(documentId, "Relation added: " + doc.getDocNumber() + " " + label(req.kind()) + " " + other.getDocNumber());
        return of(documentId);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public List<View> end(Long documentId, Long relationId, String reason) {
        Document doc = readable(documentId);
        requireWork(doc);
        DocumentRelation r = relations.findActiveOf(doc.getDocNumber()).stream().filter(x -> x.getId().equals(relationId)).findFirst()
                .orElseThrow(() -> AppException.notFound("Relation", relationId));
        r.setEndedAt(ZoneIds.nowApp());
        r.setEndedByName(Me.name());
        r.setEndReason(reason.trim());
        relations.saveAndFlush(r);
        checks.findFirstByRelationIdAndCheckedAtIsNull(r.getId()).ifPresent(c -> {
            c.setChangeNeeded(false);
            c.setNote("Relation ended: " + (reason.trim().length() > 900 ? reason.trim().substring(0, 900) : reason.trim()));
            c.setCheckedByName(Me.name());
            c.setCheckedAt(ZoneIds.nowApp());
            checks.save(c);
        });
        audit(documentId, "Relation ended: " + r.getDocNumber() + " " + label(r.getKind()) + " " + r.getOtherNumber() + ". Reason: " + reason.trim());
        return of(documentId);
    }

    private String parentOf(String number) {
        return relations.findActiveOf(number).stream().filter(r -> r.getKind() == Kind.PARENT && r.getDocNumber().equals(number))
                .map(DocumentRelation::getOtherNumber).findFirst().orElse(null);
    }

    private static String label(Kind k) {
        return switch (k) { case PARENT -> "belongs under"; case FORM -> "uses the form"; case REFERENCE -> "refers to"; case TEMPORARY -> "is a temporary instruction for"; };
    }

    private Document readable(Long id) { return access.requireReadable(documents.findById(id).orElseThrow(() -> AppException.notFound("Document", id))); }

    private boolean mayWork(Document d) {
        return !d.isTerminal() && permissions.mayWork(d);
    }

    private void requireWork(Document d) { if (!mayWork(d)) throw DmsAccess.missing(DmsAction.UPDATE); }

    private static void audit(Long id, String text) { AuditContextHolder.set(AuditContext.builder().entityId(id).description(text).build()); }
}
