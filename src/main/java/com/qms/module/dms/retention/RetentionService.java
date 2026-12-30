package com.qms.module.dms.retention;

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

import java.util.Set;

/** The archive and legal holds. Documents are never destroyed: the archive only takes closed ones out of the everyday lists. */
@Service
@RequiredArgsConstructor
@Transactional
public class RetentionService {

    private final LegalHoldRepository   holds;
    private final DocumentRepository    documents;
    private final DocumentAccessService access;
    private final DmsAccess             permissions;

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    public void archive(Long id, String reason) {
        Document doc = open(id);
        if (!doc.isTerminal()) throw AppException.badRequest("Only obsolete, superseded and withdrawn versions go to the archive.");
        if (doc.getArchivedAt() != null) throw AppException.badRequest("This version is already in the archive.");
        if (holds.findByDocNumberAndLiftedAtIsNull(doc.getDocNumber()).isPresent()) throw AppException.badRequest("This document is on legal hold. Lift the hold first.");
        doc.setArchivedAt(ZoneIds.nowApp());
        doc.setArchivedByName(Me.name());
        documents.save(doc);
        audit(doc, "Moved to the archive. Reason: " + reason.trim());
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    public void takeOut(Long id, String reason) {
        Document doc = open(id);
        if (doc.getArchivedAt() == null) throw AppException.badRequest("This version is not in the archive.");
        doc.setArchivedAt(null);
        doc.setArchivedByName(null);
        documents.save(doc);
        audit(doc, "Taken out of the archive. Reason: " + reason.trim());
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    public void hold(Long id, String reason) {
        Document doc = open(id);
        if (holds.findByDocNumberAndLiftedAtIsNull(doc.getDocNumber()).isPresent()) throw AppException.badRequest("This document is already on legal hold.");
        holds.saveAndFlush(LegalHold.builder().docNumber(doc.getDocNumber()).reason(reason.trim()).placedByName(Me.name()).placedAt(ZoneIds.nowApp()).build());
        audit(doc, "Legal hold placed on all versions. Reason: " + reason.trim());
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    public void lift(Long id, String reason) {
        Document doc = open(id);
        LegalHold h = holds.findByDocNumberAndLiftedAtIsNull(doc.getDocNumber()).orElseThrow(() -> AppException.badRequest("This document is not on legal hold."));
        h.setLiftedAt(ZoneIds.nowApp());
        h.setLiftedByName(Me.name());
        h.setLiftReason(reason.trim());
        holds.save(h);
        audit(doc, "Legal hold lifted. Reason: " + reason.trim());
    }

    /** Adds what this person can do here to the document's actions. */
    @Transactional(readOnly = true)
    public void addActions(Document doc, LegalHold hold, Set<String> can) {
        if (!permissions.has(DmsAction.RETENTION)) return;
        can.add(hold == null ? "hold" : "liftHold");
        if (doc.getArchivedAt() != null) can.add("takeFromArchive");
        else if (doc.isTerminal() && hold == null) can.add("moveToArchive");
    }

    @Transactional(readOnly = true)
    public LegalHold holdOn(String docNumber) { return holds.findByDocNumberAndLiftedAtIsNull(docNumber).orElse(null); }

    private Document open(Long id) {
        permissions.require(DmsAction.RETENTION);
        return access.requireReadable(documents.findById(id).orElseThrow(() -> AppException.notFound("Document", id)));
    }

    private static void audit(Document d, String text) {
        AuditContextHolder.set(AuditContext.builder().entityId(d.getId()).description(d.getDocNumber() + " v" + d.getVersion() + ": " + text).build());
    }
}
