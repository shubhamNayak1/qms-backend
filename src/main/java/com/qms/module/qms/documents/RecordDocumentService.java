package com.qms.module.qms.documents;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.Me;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.qms.common.service.QmsRecordGuard;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import com.qms.module.audit.service.RecordChangeLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** Documents of a QMS record, and the records of a document. Each side keeps its own access rules. */
@Service
@RequiredArgsConstructor
@Transactional
public class RecordDocumentService {

    private final RecordDocumentRepository links;
    private final QmsRecordLookupService   records;
    private final QmsRecordGuard           guard;
    private final QmsAccess                access;
    private final RecordChangeLogService   changeLog;
    private final DocumentRepository       documents;
    private final DocumentAccessService    documentAccess;

    /** @param currentId the version in use now, when the person can open it; {@code version} is the one that was added */
    public record DocumentView(Long id, String docNumber, String title, String version, Long currentId, String currentVersion, String addedByName, LocalDateTime addedAt) {}
    public record Of(boolean mayEdit, List<DocumentView> documents) {}
    public record RecordView(String recordType, Long recordId, String recordNumber, String title, String status, String version) {}

    @Transactional(readOnly = true)
    public Of of(QmsRecordType type, Long recordId) {
        QmsRecord r = open(type, recordId);
        return new Of(!QmsAccess.isFinished(r.getStatus()), links.findByRecordTypeAndRecordIdAndEndedAtIsNullOrderByIdAsc(type, recordId).stream().map(this::view).toList());
    }

    public Of add(QmsRecordType type, Long recordId, Long documentId) {
        QmsRecord r = openForChange(type, recordId);
        Document d = documentAccess.requireReadable(documents.findById(documentId).orElseThrow(() -> AppException.notFound("Document", documentId)));
        if (links.findByRecordTypeAndRecordIdAndEndedAtIsNullOrderByIdAsc(type, recordId).stream().anyMatch(l -> l.getDocNumber().equals(d.getDocNumber()))) {
            throw AppException.badRequest("This document is already on the record.");
        }
        links.saveAndFlush(RecordDocument.builder().recordType(type).recordId(recordId).recordNumber(r.getRecordNumber()).docNumber(d.getDocNumber()).documentId(d.getId())
                .version(d.getVersion()).addedByName(Me.name()).addedAt(ZoneIds.nowApp()).build());
        log(r, type, null, d.getDocNumber() + " v" + d.getVersion(), null);
        return of(type, recordId);
    }

    public Of end(Long linkId, String reason) {
        RecordDocument l = links.findById(linkId).filter(x -> x.getEndedAt() == null).orElseThrow(() -> AppException.notFound("Document of the record", linkId));
        QmsRecord r = openForChange(l.getRecordType(), l.getRecordId());
        l.setEndedAt(ZoneIds.nowApp());
        l.setEndedByName(Me.name());
        l.setEndReason(reason.trim());
        links.saveAndFlush(l);
        log(r, l.getRecordType(), l.getDocNumber() + " v" + l.getVersion(), null, reason.trim());
        return of(l.getRecordType(), l.getRecordId());
    }

    /** The records a document belongs to, without those this person can't open. */
    @Transactional(readOnly = true)
    public List<RecordView> recordsOf(Long documentId) {
        Document d = documentAccess.requireReadable(documents.findById(documentId).orElseThrow(() -> AppException.notFound("Document", documentId)));
        return links.findByDocNumberAndEndedAtIsNullOrderByIdDesc(d.getDocNumber()).stream().map(l -> {
            QmsRecord r;
            try { r = records.findByTypeAndId(l.getRecordType(), l.getRecordId()); } catch (AppException gone) { return null; }
            return access.canView(r) ? new RecordView(l.getRecordType().name(), l.getRecordId(), r.getRecordNumber(), r.getTitle(), r.getStatus().name(), l.getVersion()) : null;
        }).filter(Objects::nonNull).toList();
    }

    private QmsRecord open(QmsRecordType type, Long recordId) {
        if (!QmsAction.covers(type)) throw AppException.badRequest("This kind of record has no documents.");
        QmsRecord r = records.findByTypeAndId(type, recordId);
        access.requireView(r);
        return r;
    }

    /** The same rule as for files: whoever works with the record, until it is finished. */
    private QmsRecord openForChange(QmsRecordType type, Long recordId) {
        guard.requireNotSystemAccount();
        QmsRecord r = open(type, recordId);
        if (QmsAccess.isFinished(r.getStatus())) throw AppException.badRequest("This record is finished, so its documents can no longer be changed.");
        return r;
    }

    private void log(QmsRecord r, QmsRecordType type, String before, String after, String reason) {
        changeLog.logOne(type.name(), r.getId(), r.getRecordNumber(), "document", "Document", before, after, RecordChangeLog.ChangeKind.UPDATE, reason, null);
    }

    private DocumentView view(RecordDocument l) {
        Document then = documents.findById(l.getDocumentId()).orElse(null);
        Document now = documents.findAllVersionsByDocNumber(l.getDocNumber()).stream().filter(Document::isEffective).findFirst().orElse(then);
        boolean named = now != null && documentAccess.canSeeTitle(now), open = now != null && documentAccess.canRead(now);
        return new DocumentView(l.getId(), l.getDocNumber(), named ? now.getTitle() : "Protected document", l.getVersion(), open ? now.getId() : null,
                now == null ? null : now.getVersion(), l.getAddedByName(), l.getAddedAt());
    }
}
