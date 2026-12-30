package com.qms.module.dms.relation;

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
