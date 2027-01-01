package com.qms.module.dms.service;

import com.qms.common.exception.AppException;
import com.qms.common.response.PageResponse;
import com.qms.module.dms.dto.request.*;
import com.qms.module.dms.dto.response.*;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsAction;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.copy.CopyService;
import com.qms.module.dms.copy.DmsSettingsRepository;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.entity.DocumentDownloadLog;
import com.qms.module.dms.entity.DocumentReview;
import com.qms.module.dms.enums.ApprovalStep;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.*;
import com.qms.module.dms.service.storage.StorageService;
import com.qms.module.dms.type.DocumentType;
import com.qms.module.dms.type.DocumentTypeService;
import com.qms.module.dms.workflow.DocumentWorkflowService;
import com.qms.module.user.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import com.qms.module.dms.change.ChangeRequest;
import com.qms.module.dms.change.ChangeRules;
import com.qms.module.dms.personal.FavouriteRepository;
import com.qms.module.dms.reading.Reading;
import com.qms.module.dms.reading.ReadingService;
import com.qms.module.dms.retention.LegalHold;
import com.qms.module.dms.retention.RetentionService;
import com.qms.module.dms.text.DocumentTextService;
import com.qms.module.dms.type.VersionScheme;
import com.qms.module.dms.access.Me;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.AuditValueSerializer;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentService {

    private final DocumentRepository            documentRepository;
    private final DocumentApprovalRepository    approvalRepository;
    private final DocumentDownloadLogRepository downloadLogRepository;
    private final StorageService                storageService;
    private final FileValidator                 fileValidator;
    private final DocumentWorkflowService       workflowService;
    private final AuditValueSerializer          auditSerializer;
    private final DocumentFiles                 files;
    private final CopyService                   copies;
    private final DmsSettingsRepository         settings;
    private final ArchivedDownloadLogRepository archivedDownloadLogRepository;
    private final DocumentReviewRepository      reviewRepository;
    private final DocumentNumberService         numberService;
    private final DocumentAccessService         accessService;
    private final DmsAccess                     permissions;
    private final DmsPeople                     people;
    private final DocumentTypeService           types;
    private final ChangeRules                   changes;
    private final ReadingService                reading;
    private final DocumentTextService           texts;
    private final RetentionService              retention;
    private final FavouriteRepository           favourites;
    private final com.qms.module.dms.relation.Dependents dependents;
    private final ApplicationEventPublisher     events;

    @Value("${dms.versioning.warning-days:30}")
    private int expiryWarningDays;

    // ─── Upload (new document) ────────────────────────────────

    @Audited(action = AuditAction.UPLOAD, module = AuditModule.DOCUMENT, entityType = "Document", description = "Document record created")
    @Transactional
    public DocumentResponse upload(MultipartFile file, MultipartFile pdf, UploadRequest req) {
        permissions.require(DmsAction.UPLOAD);
        DocumentType type = types.forNew(req.getCategory());
        checkDetails(req.getEffectiveDate(), req.getReviewDate(), req.getExpiryDate(), req.getAccessLevel(), req.getDepartment());
        if (req.isTemporary() && req.getExpiryDate() == null) throw AppException.badRequest("A temporary instruction needs an expiry date.");
        User owner = req.getOwnerId() != null ? person(req.getOwnerId()) : null;
        // 1. Validate file: MIME, size, virus scan
        boolean onPaper = withoutFile(file, req, type);
        String mimeType  = onPaper ? null : fileValidator.validateAndDetectMimeType(file);
        String checksum  = onPaper ? null : fileValidator.computeChecksum(file);
        if (!req.isAllowDuplicate()) refuseSimilar(req.getTitle(), checksum);

        Authentication auth = currentAuth();
        String username = auth != null ? auth.getName() : "SYSTEM";

        // 2. Generate doc number and store file
        String docNumber   = blankToNull(req.getReservedNumber()) != null ? numberService.take(req.getReservedNumber().trim(), type.getCode())
                : blankToNull(req.getKeepNumber()) != null ? numberService.adopt(req.getKeepNumber())
                : numberService.next(type.getCode(), req.getDepartment());
        int[] start = {1, 0};
        if (blankToNull(req.getKeepVersion()) != null) {
            permissions.require(DmsAction.NUMBERING);
            start = type.scheme().parse(req.getKeepVersion().trim());
        }
        String version = type.scheme().label(start[0], start[1]);

        // 3. Build entity
        Document doc = Document.builder()
                .docNumber(docNumber)
                .version(version)
                .majorVersion(start[0])
                .minorVersion(start[1])
                .title(req.getTitle())
                .description(req.getDescription())
                .category(type.getCode())
                .status(DocumentStatus.DRAFT)
                .accessLevel(req.getAccessLevel() != null
                        ? req.getAccessLevel()
                        : com.qms.module.dms.enums.AccessLevel.PUBLIC)
                .department(req.getDepartment())
                .tags(req.getTags())
                .site(blankToNull(req.getSite())).process(blankToNull(req.getProcess())).riskLevel(req.getRiskLevel())
                .retentionCategory(blankToNull(req.getRetentionCategory()))
                .publisher(blankToNull(req.getPublisher())).edition(blankToNull(req.getEdition())).sourceLink(blankToNull(req.getSourceLink()))
                .temporary(req.isTemporary())
                .authorId(extractUserId(auth))
                .authorName(username)
                .ownerId(owner != null ? owner.getId() : extractUserId(auth))
                .ownerName(owner != null ? DmsPeople.nameOf(owner) : username)
                .originalFilename(onPaper ? null : file.getOriginalFilename())
                .mimeType(mimeType)
                .fileSizeBytes(onPaper ? null : file.getSize())
                .sha256Checksum(checksum)
                .paperLocation(onPaper ? blankToNull(req.getPaperLocation()) : null)
                .effectiveDate(req.getEffectiveDate())
                .expiryDate(req.getExpiryDate())
                .reviewDate(req.getReviewDate())
                .changeSummary(req.getChangeSummary())
                .isControlled(req.getIsControlled() != null ? req.getIsControlled() : true)
                .downloadCount(0L)
                .build();
        requireDetails(doc, type);
        if (!onPaper) doc.setStorageKey(storageService.store(file, docNumber, version));
        addPdf(doc, pdf);

        Document saved = documentRepository.save(doc);
        changes.carryOut(saved, req.getChangeRequestIds() == null ? List.of() : req.getChangeRequestIds(), Boolean.TRUE.equals(type.getChangeRequest()));
        log.info("Document uploaded: {} v{} by {}", docNumber, version, username);
        if (owner != null) tell(DocumentEvent.Kind.OWNER_CHANGED, saved, null);
        return toResponse(saved);
    }

    // ─── Upload new version ───────────────────────────────────

    @Audited(action = AuditAction.UPLOAD, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse uploadNewVersion(Long parentId, MultipartFile file, MultipartFile pdf, UploadRequest req) {
        permissions.require(DmsAction.UPLOAD);
        Document parent = findReadableById(parentId);
        documentRepository.waitFor("version:" + parent.getDocNumber());
        List<Document> versions = documentRepository.findAllVersionsByDocNumber(parent.getDocNumber());
        String problem = newVersionProblem(parent, versions);
        if (problem != null) throw AppException.badRequest(problem);
        checkDetails(req.getEffectiveDate(), req.getReviewDate(), req.getExpiryDate(), null, null);

        DocumentType type = types.of(parent.getCategory());
        boolean onPaper = withoutFile(file, req, type);
        String mimeType  = onPaper ? null : fileValidator.validateAndDetectMimeType(file);
        String checksum  = onPaper ? null : fileValidator.computeChecksum(file);
        if (!req.isAllowDuplicate()) refuseSameFile(versions, checksum);
        Authentication auth = currentAuth();
        String username = auth != null ? auth.getName() : "SYSTEM";

        // Next free number — major bump if the parent was returned. Withdrawn
        // versions keep theirs, so count on from the highest one in use.
        int newMajor = parent.getMajorVersion();
        int newMinor;
        if (parent.getStatus() == DocumentStatus.REJECTED || req.isMajorVersion() || type.scheme() != VersionScheme.DECIMAL) {
            newMajor = versions.stream().mapToInt(Document::getMajorVersion).max().orElse(newMajor) + 1;
            newMinor = 0;
        } else {
            int major = newMajor;
            newMinor = versions.stream().filter(v -> v.getMajorVersion() == major)
                    .mapToInt(Document::getMinorVersion).max().orElse(parent.getMinorVersion()) + 1;
        }
        String newVersion = type.scheme().label(newMajor, newMinor);

        String storageKey = onPaper ? null : storageService.store(file, parent.getDocNumber(), newVersion);

        // The parent stays effective until this version replaces it (see goLive).

        Document newDoc = Document.builder()
                .docNumber(parent.getDocNumber())
                .version(newVersion)
                .majorVersion(newMajor)
                .minorVersion(newMinor)
                .title(req.getTitle() != null ? req.getTitle() : parent.getTitle())
                .description(req.getDescription() != null ? req.getDescription() : parent.getDescription())
                .category(parent.getCategory())
                .status(DocumentStatus.DRAFT)
                .accessLevel(parent.getAccessLevel())
                .department(parent.getDepartment())
                .tags(req.getTags() != null ? req.getTags() : parent.getTags())
                .site(req.getSite() != null ? blankToNull(req.getSite()) : parent.getSite())
                .process(req.getProcess() != null ? blankToNull(req.getProcess()) : parent.getProcess())
                .riskLevel(req.getRiskLevel() != null ? req.getRiskLevel() : parent.getRiskLevel())
                .retentionCategory(req.getRetentionCategory() != null ? blankToNull(req.getRetentionCategory()) : parent.getRetentionCategory())
                .authorId(extractUserId(auth))
                .authorName(username)
                .ownerId(parent.getOwnerId())
                .ownerName(parent.getOwnerName())
                .originalFilename(onPaper ? null : file.getOriginalFilename())
                .storageKey(storageKey)
                .paperLocation(onPaper ? blankToNull(req.getPaperLocation()) : null)
                .publisher(req.getPublisher() != null ? blankToNull(req.getPublisher()) : parent.getPublisher())
                .edition(req.getEdition() != null ? blankToNull(req.getEdition()) : parent.getEdition())
                .sourceLink(req.getSourceLink() != null ? blankToNull(req.getSourceLink()) : parent.getSourceLink())
                .temporary(parent.getTemporary())
                .mimeType(mimeType)
                .fileSizeBytes(onPaper ? null : file.getSize())
                .sha256Checksum(checksum)
                .effectiveDate(req.getEffectiveDate())
                .expiryDate(req.getExpiryDate() != null ? req.getExpiryDate() : ifAhead(parent.getExpiryDate()))
                .reviewDate(req.getReviewDate() != null ? req.getReviewDate() : ifAhead(parent.getReviewDate()))
                .changeSummary(req.getChangeSummary())
                .isControlled(parent.getIsControlled())
                .parentId(parentId)
                .downloadCount(0L)
                .build();

        if (Boolean.TRUE.equals(newDoc.getTemporary()) && newDoc.getExpiryDate() == null) throw AppException.badRequest("A temporary instruction needs an expiry date.");
        addPdf(newDoc, pdf);
        if (!req.isAllowDuplicate()) refuseSameFile(versions, newDoc.getSha256Checksum());
        Document saved = documentRepository.save(newDoc);
        // A corrected version carries on what the returned one was asked for.
        changes.carryOut(saved, req.getChangeRequestIds(), Boolean.TRUE.equals(type.getChangeRequest()) && parent.getStatus() != DocumentStatus.REJECTED);
        log.info("New version uploaded: {} v{} by {}", saved.getDocNumber(), newVersion, username);
        return toResponse(saved);
    }

    // ─── Queries ──────────────────────────────────────────────

    public PageResponse<DocumentResponse> search(DocumentFilter filter, int page, int size) {
        // Access rules are part of the query (not a post-filter) so paging and
        // totals only count documents the caller may read. The Criteria API only
        // binds non-null filters, so the Hibernate 6 null-as-bytea issue the old
        // JPQL query worked around does not arise.
        filter.setUserId(extractUserId(currentAuth()));
        filter.setTextMatches(filter.isInText() ? texts.containing(filter.getSearch()) : null);
        Specification<Document> spec = DocumentSpecification
                .filter(filter)
                .and(accessService.readableSpec());
        return PageResponse.of(
                documentRepository.findAll(spec,
                        PageRequest.of(page, size, Sort.by("createdAt").descending()))
                        .map(this::toResponse));
    }

    public DocumentResponse getById(Long id) {
        Document doc = findReadableById(id);
        DocumentResponse res = toResponse(doc);
        Authentication auth = currentAuth();
        Long me = extractUserId(auth);
        res.setAuthoredByMe(DocumentWorkflowService.isAuthor(doc, me, auth != null ? auth.getName() : null));
        res.setApprovedByMe(DocumentWorkflowService.hasApproved(doc, me));
        List<Document> versions = documentRepository.findAllVersionsByDocNumber(doc.getDocNumber());
        res.setNewVersionProblem(newVersionProblem(doc, versions));
        if (doc.isTerminal()) {
            versions.stream().filter(v -> v.isEffective() && accessService.canRead(v)).findFirst()
                    .ifPresent(v -> { res.setCurrentId(v.getId()); res.setCurrentVersion(v.getVersion()); });
        }
        DocumentType type = types.of(doc.getCategory());
        res.setInOrder(doc.isDraft() ? Boolean.TRUE.equals(type.getInOrder()) : DocumentWorkflowService.pendingOf(doc).stream().anyMatch(a -> a.getSequenceNo() != null));
        res.setApproversNeeded(doc.isDraft() || doc.getApproversNeeded() == null ? workflowService.needed(type) : doc.getApproversNeeded());
        if (doc.getStatus() == DocumentStatus.UNDER_REVIEW) res.setApprovalsGiven((int) doc.getApprovals().stream()
                .filter(a -> a.getStep() == ApprovalStep.APPROVAL && a.getDecision() == DocumentStatus.APPROVED).count());
        res.setReviewStep(Boolean.TRUE.equals(type.getReviewStep()));
        if (doc.isDraft()) {
            List<String> missing = new java.util.ArrayList<>(type.missingIn(doc));
            if (doc.needsPdf()) missing.add("a PDF of the file");
            texts.emptySections(doc).forEach(s -> missing.add("the text of “" + s + "”"));
            res.setMissingDetails(missing);
        }
        if (!doc.isTerminal() && !doc.isEffective()) res.setReleaseProblem(releaseProblem(doc));
        if (doc.getStatus() == DocumentStatus.APPROVED) {
            List<Reading> asked = reading.askedFor(id);
            res.setReadersAsked(asked.size());
            res.setReadersDone((int) asked.stream().filter(r -> !r.isOpen()).count());
        }
        res.setApprovers(DocumentWorkflowService.pendingOf(doc).stream()
                .map(a -> new PersonResponse(a.getApproverId(), a.getApproverName(), null, null)).toList());
        res.setActions(actionsFor(doc, res.getNewVersionProblem()));
        LegalHold hold = retention.holdOn(doc.getDocNumber());
        if (hold != null) { res.setHoldReason(hold.getReason()); res.setHoldByName(hold.getPlacedByName()); res.setHoldSince(hold.getPlacedAt()); }
        retention.addActions(doc, hold, res.getActions());
        res.setFavourite(me != null && favourites.existsByUserIdAndDocNumberAndActiveTrue(me, doc.getDocNumber()));
        res.setMajorVersions(type.scheme() == VersionScheme.DECIMAL);
        res.setReadRequired(needsReading(doc, me));
        res.setReadDueOn(reading.openFor(id, me).map(Reading::getDueOn).orElse(null));
        if (res.getReadRequired() && me != null) {
            List<DocumentDownloadLog> mine = readingsOf(id, me);
            res.setReadAcknowledgedAt(acknowledgedAt(mine));
            if (res.getReadAcknowledgedAt() == null) {
                res.setReadLogId(mine.stream().filter(l -> !Boolean.TRUE.equals(l.getAcknowledged()))
                        .map(DocumentDownloadLog::getId).findFirst().orElse(null));
            }
        }
        return res;
    }

    /** Who downloaded this version and who confirmed reading it, one row per person. */
    public List<DocumentReaderResponse> getReaders(Long id) {
        permissions.requireHistory(findReadableById(id));
        Map<String, List<DocumentDownloadLog>> byUser = downloadLogRepository
                .findAllByDocumentIdOrderByDownloadedAtDesc(id).stream()
                .filter(DocumentDownloadLog::isReading)
                .collect(Collectors.groupingBy(l -> String.valueOf(l.getUsername()), LinkedHashMap::new, Collectors.toList()));
        return byUser.entrySet().stream()
                .map(e -> new DocumentReaderResponse(e.getKey(), e.getValue().get(0).getDownloadedAt(),
                        acknowledgedAt(e.getValue())))
                .toList();
    }

    public DocumentResponse getCurrentVersion(String docNumber) {
        Document doc = documentRepository
                .findCurrentEffectiveByDocNumber(docNumber)
                .filter(accessService::canRead)
                .orElseThrow(() -> AppException.notFound(
                        "No effective document found with number: " + docNumber));
        return toResponse(doc);
    }

    public List<VersionSummaryResponse> getVersionHistory(String docNumber) {
        List<Document> versions = documentRepository.findAllVersionsByDocNumber(docNumber).stream()
                .filter(accessService::canRead).toList();
        if (versions.isEmpty()) {
            throw AppException.notFound("Document not found with number: " + docNumber);
        }
        permissions.requireHistory(versions.get(0));
        String latest = versions.get(0).getVersion();
        return versions.stream()
                .map(d -> VersionSummaryResponse.builder()
                        .id(d.getId()).version(d.getVersion()).status(d.getStatus())
                        .changeSummary(d.getChangeSummary()).authorName(d.getAuthorName())
                        .createdAt(d.getCreatedAt()).approvedAt(d.getApprovedAt())
                        .approvedByName(d.getApprovedByName())
                        .isCurrent(d.getVersion().equals(latest))
                        .build())
                .toList();
    }

    public List<ApprovalResponse> getApprovals(Long documentId) {
        permissions.requireHistory(findReadableById(documentId));
        return approvalRepository.findByDocument_IdOrderByCreatedAtAsc(documentId)
                .stream().map(this::toApprovalResponse).toList();
    }

    // ─── Metadata update ──────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse updateMetadata(Long id, UpdateDocumentRequest req) {
        Document doc = findReadableById(id);
        requireWork(doc);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(doc)))
                .build());
        if (doc.getStatus() != DocumentStatus.DRAFT) {
            throw AppException.badRequest(
                    "Only DRAFT documents can have their metadata updated. Current: " + doc.getStatus());
        }
        if (req.getTitle() != null) {
            if (req.getTitle().isBlank()) throw AppException.badRequest("Title is required");
            doc.setTitle(req.getTitle());
        }
        if (req.getDescription()  != null) doc.setDescription(req.getDescription());
        if (req.getDepartment()   != null) doc.setDepartment(req.getDepartment());
        if (req.getTags()         != null) doc.setTags(req.getTags());
        if (req.getAccessLevel()  != null) doc.setAccessLevel(req.getAccessLevel());
        if (req.getEffectiveDate() != null) doc.setEffectiveDate(req.getEffectiveDate());
        if (req.getExpiryDate()   != null) doc.setExpiryDate(req.getExpiryDate());
        if (req.getReviewDate()   != null) doc.setReviewDate(req.getReviewDate());
        if (req.getSite()     != null) doc.setSite(blankToNull(req.getSite()));
        if (req.getProcess()  != null) doc.setProcess(blankToNull(req.getProcess()));
        if (req.getRiskLevel() != null || req.isClearRiskLevel()) doc.setRiskLevel(req.getRiskLevel());
        if (req.getPublisher()  != null) doc.setPublisher(blankToNull(req.getPublisher()));
        if (req.getEdition()    != null) doc.setEdition(blankToNull(req.getEdition()));
        if (req.getSourceLink() != null) doc.setSourceLink(blankToNull(req.getSourceLink()));
        if (req.getRetentionCategory() != null) doc.setRetentionCategory(blankToNull(req.getRetentionCategory()));
        if (req.getPaperLocation() != null && !doc.hasFile() && !req.getPaperLocation().isBlank()) doc.setPaperLocation(req.getPaperLocation().trim());
        Set<String> clear = req.getClearDates() != null ? req.getClearDates() : Set.of();
        if (clear.contains("effectiveDate")) doc.setEffectiveDate(null);
        if (clear.contains("expiryDate"))    doc.setExpiryDate(null);
        if (clear.contains("reviewDate"))    doc.setReviewDate(null);
        if (req.getChangeSummary() != null) doc.setChangeSummary(req.getChangeSummary());
        if (req.getIsControlled() != null) doc.setIsControlled(req.getIsControlled());
        if (req.getOwnerId() != null && !req.getOwnerId().equals(doc.getOwnerId())) setOwner(doc, person(req.getOwnerId()));
        checkDetails(null, doc.getReviewDate(), doc.getExpiryDate(), doc.getAccessLevel(), doc.getDepartment());
        if (doc.getEffectiveDate() != null && doc.getExpiryDate() != null && !doc.getExpiryDate().isAfter(doc.getEffectiveDate())) {
            throw AppException.badRequest("The expiry date must be after the effective date.");
        }
        if (Boolean.TRUE.equals(doc.getTemporary()) && doc.getExpiryDate() == null) throw AppException.badRequest("A temporary instruction needs an expiry date.");
        requireDetails(doc, types.of(doc.getCategory()));
        return toResponse(documentRepository.save(doc));
    }

    /** Adds the PDF of a draft that was uploaded as Word, Excel, … or puts a better one in its place. */
    @Audited(action = AuditAction.UPLOAD, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public DocumentResponse addPdf(Long id, MultipartFile pdf) {
        Document doc = findReadableById(id);
        requireWork(doc);
        if (!doc.isDraft()) throw AppException.badRequest("Only a draft can get a PDF. Start a new version instead.");
        if (!mayTakePdf(doc)) throw AppException.badRequest("This version doesn't need a PDF of its own.");
        if (pdf == null || pdf.isEmpty()) throw AppException.badRequest("Choose the PDF.");
        String before = doc.isPdf() ? doc.getOriginalFilename() : null;
        addPdf(doc, pdf);
        documentRepository.save(doc);
        texts.take(id);
        AuditContextHolder.set(AuditContext.builder().description("PDF " + (before == null ? "added" : "\"" + before + "\" replaced") + " for " + doc.getDocNumber() + " v" + doc.getVersion()
                + ": \"" + doc.getOriginalFilename() + "\", made from \"" + doc.getSourceFilename() + "\"").build());
        return getById(id);
    }

    private static boolean mayTakePdf(Document doc) { return doc.needsPdf() || doc.hasSource(); }

    /** The source stays; the PDF becomes what people read and get. */
    private void addPdf(Document doc, MultipartFile pdf) {
        if (pdf == null || pdf.isEmpty()) return;
        if (!mayTakePdf(doc)) throw AppException.badRequest("The document is a PDF already, so it needs no second one.");
        String mime = fileValidator.validateAndDetectMimeType(pdf);
        if (!mime.contains("pdf")) throw AppException.badRequest("\"" + pdf.getOriginalFilename() + "\" is no PDF.");
        doc.takePdf(storageService.store(pdf, doc.getDocNumber(), doc.getVersion()), pdf.getOriginalFilename(), mime, pdf.getSize(), fileValidator.computeChecksum(pdf));
    }

    // ─── Workflow transitions ─────────────────────────────────

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse submit(Long id, SubmitRequest req) {
        Document doc = findReadableById(id);
        requireWork(doc);
        checkDetails(null, doc.getReviewDate(), doc.getExpiryDate(), doc.getAccessLevel(), doc.getDepartment());
        DocumentType type = types.of(doc.getCategory());
        requireDetails(doc, type);
        requireText(doc);
        requirePdf(doc);
        List<User> reviewers = List.of();
        if (Boolean.TRUE.equals(type.getReviewStep())) {
            reviewers = chosen(doc, DmsAction.CHECK, req.getReviewerIds());
            requireSomeone(doc, DmsAction.CHECK, Set.of(), 1);
        }
        List<User> approvers = chosen(doc, DmsAction.APPROVE, req.getApproverIds());
        requireSomeone(doc, DmsAction.APPROVE, reviewers.stream().map(User::getId).collect(Collectors.toSet()), workflowService.needed(type));
        workflowService.submit(doc, blankToNull(req.getComments()), type, reviewers, approvers);
        tell(DocumentEvent.Kind.SUBMITTED, doc, req.getComments());
        return toResponse(documentRepository.save(doc));
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse approve(Long id, ApprovalRequest req) {
        Document doc = findReadableById(id);
        permissions.require(stepAction(doc));
        Long me = extractUserId(currentAuth());
        Set<Long> before = askedNow(doc);
        boolean reviewed = workflowService.approve(doc, blankToNull(req.getComments()), types.of(doc.getCategory()), people.actingFor(me));
        if (reviewed) {
            if (DocumentWorkflowService.pendingOf(doc).isEmpty()) requireSomeone(doc, DmsAction.APPROVE, Set.of(), 1);
            tell(DocumentEvent.Kind.REVIEWED, doc, req.getComments());
        } else if (doc.getStatus() == DocumentStatus.UNDER_REVIEW) {
            Set<Long> next = askedNow(doc);
            next.removeAll(before);
            if (!next.isEmpty()) events.publishEvent(new DocumentEvent(DocumentEvent.Kind.ASKED_TO_APPROVE, id, me, doc.getSubmissionComment(), next));   // whose turn it is now
        }
        Document saved = documentRepository.save(doc);
        if (doc.getStatus() == DocumentStatus.APPROVED) {
            tell(DocumentEvent.Kind.APPROVED, doc, req.getComments());
            reading.bringUpToDate(doc.getDocNumber());   // people read it before it is in use
        }
        return toResponse(saved);
    }

    @Audited(action = AuditAction.REJECT, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse reject(Long id, ApprovalRequest req) {
        Document doc = findReadableById(id);
        permissions.require(stepAction(doc));
        workflowService.reject(doc, req.getComments(), people.actingFor(extractUserId(currentAuth())));
        tell(DocumentEvent.Kind.RETURNED, doc, req.getComments());
        return toResponse(documentRepository.save(doc));
    }

    @Audited(action = AuditAction.PUBLISH, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse publish(Long id, PublishRequest req) {
        Document doc = findReadableById(id);
        permissions.require(DmsAction.PUBLISH);
        String problem = releaseProblem(doc);
        if (problem != null) throw AppException.badRequest(problem);
        workflowService.publish(doc, req.getEffectiveDate());
        if (doc.isEffective()) return goLive(doc);
        Document saved = documentRepository.save(doc);
        tell(DocumentEvent.Kind.SCHEDULED, doc, null);
        reading.bringUpToDate(doc.getDocNumber());   // everyone has read it by that day
        return toResponse(saved);
    }

    /** Called by EffectiveDateScheduler on the scheduled date. */
    @Audited(action = AuditAction.PUBLISH, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0,
             description = "Became effective on its scheduled date")
    @Transactional
    public DocumentResponse activateScheduled(Long id) {
        Document doc = findById(id);
        workflowService.activateScheduled(doc);
        return goLive(doc);
    }

    /** The document is now effective: the version it replaces is superseded in the same transaction. */
    private DocumentResponse goLive(Document doc) {
        List<Document> old = documentRepository.findAllVersionsByDocNumber(doc.getDocNumber()).stream()
                .filter(v -> v.isEffective() && !v.getId().equals(doc.getId())).toList();
        boolean replaced = !old.isEmpty();
        old.forEach(v -> {
                    workflowService.supersede(v);
                    keep(v);
                    documentRepository.save(v);
                    int recalled = copies.recallAll(v, "Version " + doc.getVersion() + " is effective");
                    if (recalled > 0) AuditContextHolder.set(AuditContext.builder().description("Version " + doc.getVersion()
                            + " made effective. Copies of version " + v.getVersion() + " recalled: " + recalled).build());
                });
        Integer months = types.of(doc.getCategory()).getReviewMonths();
        if (doc.getReviewDate() == null && months != null) doc.setReviewDate(doc.getEffectiveDate().plusMonths(months));
        tell(DocumentEvent.Kind.EFFECTIVE, doc, doc.getChangeSummary());
        if (replaced) dependents.changed(doc, "version " + doc.getVersion() + " is effective");
        changes.wentLive(doc);
        List<String> unread = reading.askedFor(doc.getId()).stream().filter(Reading::isOpen).map(Reading::getUserName).toList();
        if (!unread.isEmpty()) tell(DocumentEvent.Kind.NOT_ALL_READ, doc, "Not read yet by " + String.join(", ", unread));
        Document saved = documentRepository.save(doc);
        reading.bringUpToDate(doc.getDocNumber());
        return toResponse(saved);
    }

    /** Called by DocumentExpiryScheduler once the expiry date has passed. */
    @Audited(action = AuditAction.OBSOLETE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0,
             description = "Became obsolete: expiry date passed")
    @Transactional
    public DocumentResponse expire(Long id) {
        Document doc = findById(id);
        workflowService.obsolete(doc, "Expiry date passed");
        keep(doc);
        copies.recallAll(doc, "The document has expired");
        reading.bringUpToDate(doc.getDocNumber());
        tell(DocumentEvent.Kind.EXPIRED, doc, null);
        dependents.changed(doc, "expired, no longer in use");
        return toResponse(documentRepository.save(doc));
    }

    /** Carries out an accepted request to retire the document (ChangeService): two people are always involved. */
    @Audited(action = AuditAction.OBSOLETE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse retire(Long id, String reason) {
        Document doc = findReadableById(id);
        permissions.require(DmsAction.OBSOLETE);
        workflowService.obsolete(doc, reason);
        keep(doc);
        copies.recallAll(doc, "The document is obsolete: " + reason);
        dependents.changed(doc, "obsolete, no longer in use");
        reading.bringUpToDate(doc.getDocNumber());
        return toResponse(documentRepository.save(doc));
    }

    // ─── Emergency release ────────────────────────────────────

    @Audited(action = AuditAction.PUBLISH, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse releaseInEmergency(Long id, EmergencyRequest req) {
        Document doc = findReadableById(id);
        permissions.require(DmsAction.EMERGENCY);
        if (DocumentWorkflowService.isAuthor(doc, Me.id(), Me.name())) throw AppException.badRequest("You uploaded this version, so someone else must release it.");
        requireDetails(doc, types.of(doc.getCategory()));
        requireText(doc);
        requirePdf(doc);
        LocalDate checkBy = req.checkBy() != null ? req.checkBy() : today().plusDays(5);
        if (checkBy.isBefore(today()) || checkBy.isAfter(today().plusDays(30))) throw AppException.badRequest("The approval must follow within 30 days.");
        if (doc.getExpiryDate() != null && !doc.getExpiryDate().isAfter(today())) throw AppException.badRequest("This version has already expired.");
        requireSomeone(doc, DmsAction.APPROVE, Me.id() == null ? Set.of() : Set.of(Me.id()), 1);
        workflowService.releaseInEmergency(doc, req.reason().trim(), checkBy);
        DocumentResponse res = goLive(doc);
        AuditContextHolder.set(AuditContext.builder().description("Released in an emergency, approval to follow by " + checkBy + ". Reason: " + req.reason().trim()).build());
        tell(DocumentEvent.Kind.EMERGENCY, doc, req.reason());
        return res;
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse checkEmergency(Long id, EmergencyCheck req) {
        Document doc = findReadableById(id);
        permissions.require(DmsAction.APPROVE);
        if (!doc.needsEmergencyCheck()) throw AppException.badRequest("This document does not wait for an approval after an emergency release.");
        if (!mayCheckEmergency(doc)) throw AppException.badRequest("You wrote or released this version, so someone else must approve it.");
        if (!req.approved() && blankToNull(req.comments()) == null) throw AppException.badRequest("Write what needs to change.");
        workflowService.checkEmergency(doc, req.approved(), blankToNull(req.comments()));
        if (!req.approved()) {
            keep(doc);
            copies.recallAll(doc, "Not approved after its emergency release");
            dependents.changed(doc, "taken out of use after an emergency release");
            reading.bringUpToDate(doc.getDocNumber());
            tell(DocumentEvent.Kind.RETURNED, doc, req.comments());
        }
        AuditContextHolder.set(AuditContext.builder().description(req.approved() ? "Approved after its emergency release" : "Not approved after its emergency release: " + req.comments()).build());
        return toResponse(documentRepository.save(doc));
    }

    private boolean mayCheckEmergency(Document doc) {
        return permissions.has(DmsAction.APPROVE) && !DocumentWorkflowService.isAuthor(doc, Me.id(), Me.name()) && !java.util.Objects.equals(Me.id(), doc.getEmergencyById());
    }

    // ─── Documents without an active owner ────────────────────

    /** The newest version in use or in progress of every document whose owner left or was never set. */
    public List<DocumentResponse> withoutOwner() {
        permissions.require(DmsAction.UPDATE);
        Set<Long> active = people.active().stream().map(User::getId).collect(Collectors.toSet());
        Map<String, Document> newest = new LinkedHashMap<>();
        documentRepository.findAll(accessService.readableSpec()).stream()
                .filter(d -> !d.isTerminal() && !Boolean.TRUE.equals(d.getIsDeleted()) && (d.getOwnerId() == null || !active.contains(d.getOwnerId())))
                .sorted(Comparator.comparing(Document::getId))
                .forEach(d -> newest.merge(d.getDocNumber(), d, (a, b) -> a.isEffective() ? a : b));
        return newest.values().stream().map(this::toResponse).toList();
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0)
    @Transactional
    public DocumentResponse withdraw(Long id, String reason) {
        Document doc = findReadableById(id);
        requireWork(doc);
        workflowService.withdraw(doc, reason);
        keep(doc);
        Document saved = documentRepository.save(doc);
        tell(DocumentEvent.Kind.WITHDRAWN, doc, reason);
        reading.bringUpToDate(doc.getDocNumber());
        return toResponse(saved);
    }

    /** Someone chosen to approve is away or was picked by mistake. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0,
             description = "Approvers changed")
    @Transactional
    public DocumentResponse changeApprovers(Long id, SubmitRequest req) {
        Document doc = findReadableById(id);
        requireWork(doc);
        List<User> approvers = chosen(doc, stepAction(doc), req.getApproverIds());
        Set<Long> added = workflowService.changeApprovers(doc, approvers);
        AuditContextHolder.set(AuditContext.builder().description((doc.currentStep() == ApprovalStep.REVIEW ? "Reviewers" : "Approvers") + " changed to "
                + approvers.stream().map(DmsPeople::nameOf).collect(Collectors.joining(", "))).build());
        if (!added.isEmpty()) {
            events.publishEvent(new DocumentEvent(DocumentEvent.Kind.ASKED_TO_APPROVE, id, extractUserId(currentAuth()),
                    doc.getSubmissionComment(), added));
        }
        return toResponse(documentRepository.save(doc));
    }

    /** Hands the document over, together with the versions in progress. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0,
             description = "Owner changed")
    @Transactional
    public DocumentResponse changeOwner(Long id, Long ownerId, String reason) {
        Document doc = findReadableById(id);
        permissions.require(DmsAction.UPDATE);
        if (doc.isTerminal()) throw AppException.badRequest("This version is closed, so its owner stays.");
        User owner = person(ownerId);
        if (owner.getId().equals(doc.getOwnerId())) throw AppException.badRequest(DmsPeople.nameOf(owner) + " already owns this document.");
        String before = doc.getOwnerName();
        documentRepository.findAllVersionsByDocNumber(doc.getDocNumber()).stream()
                .filter(v -> !v.isTerminal() && accessService.canRead(v))
                .forEach(v -> { setOwner(v, owner); documentRepository.save(v); });
        AuditContextHolder.set(AuditContext.builder()
                .description("Owner changed from " + before + " to " + DmsPeople.nameOf(owner) + ". Reason: " + reason.trim()).build());
        tell(DocumentEvent.Kind.OWNER_CHANGED, doc, reason);
        return toResponse(doc);
    }

    // ─── Periodic review ──────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0,
             description = "Periodic review: no change needed")
    @Transactional
    public DocumentResponse review(Long id, ReviewRequest req) {
        Document doc = findReadableById(id);
        if (!mayReview(doc)) {
            permissions.require(DmsAction.REVIEW);
            throw AppException.forbidden("Only the owner reviews this document, or someone with \"" + DmsAction.VIEW_ALL.label() + "\".");
        }
        if (!doc.isEffective()) throw AppException.badRequest("Only an effective document has a periodic review.");
        DocumentReview.Outcome outcome = req.getOutcome() == null ? DocumentReview.Outcome.NO_CHANGE : req.getOutcome();
        if (req.getNextReviewDate() == null) {
            if (outcome == DocumentReview.Outcome.NO_CHANGE) throw AppException.badRequest("Next review date is required");
            // Look again soon, in case the change does not happen.
            LocalDate soon = today().plusDays(90);
            req.setNextReviewDate(doc.getExpiryDate() != null && soon.isAfter(doc.getExpiryDate()) ? doc.getExpiryDate() : soon);
        }
        if (!req.getNextReviewDate().isAfter(today())) throw AppException.badRequest("The next review date must be in the future.");
        if (doc.getExpiryDate() != null && req.getNextReviewDate().isAfter(doc.getExpiryDate())) {
            throw AppException.badRequest("This document expires on " + doc.getExpiryDate() + ". Choose a review date before that.");
        }
        Authentication auth = currentAuth();
        reviewRepository.save(DocumentReview.builder().documentId(id).outcome(outcome).dueDate(doc.getReviewDate())
                .nextReviewDate(req.getNextReviewDate()).comments(req.getComments().trim())
                .reviewedById(extractUserId(auth)).reviewedByName(currentUsername())
                .reviewedAt(LocalDateTime.now()).build());
        doc.setReviewDate(req.getNextReviewDate());
        doc.setReviewDueNotifiedAt(null);
        if (outcome != DocumentReview.Outcome.NO_CHANGE) {
            ChangeRequest r = changes.raise(outcome == DocumentReview.Outcome.CHANGE ? ChangeRequest.Kind.CHANGE : ChangeRequest.Kind.RETIRE,
                    doc, doc.getTitle(), "Periodic review: " + req.getComments().trim(), null);
            if (r != null) r.setCategory(ChangeRequest.Category.REVIEW);
            AuditContextHolder.set(AuditContext.builder().description("Periodic review: " + (outcome == DocumentReview.Outcome.CHANGE ? "change needed" : "no longer needed") + ". Request " + r.getNumber() + " raised").build());
        }
        return toResponse(documentRepository.save(doc));
    }

    public List<DocumentReview> getReviews(Long id) {
        permissions.requireHistory(findReadableById(id));
        return reviewRepository.findByDocumentIdOrderByReviewedAtDesc(id);
    }

    // ─── People to choose from ────────────────────────────────

    public List<PersonResponse> getPeople() {
        permissions.require(DmsAction.UPLOAD, DmsAction.UPDATE, DmsAction.ISSUE_COPY, DmsAction.CHANGE, DmsAction.VIEW);
        return people.active().stream().map(DmsPeople::toResponse).toList();
    }

    public List<PersonResponse> getApproverCandidates(Long id, ApprovalStep step) {
        Document doc = findReadableById(id);
        requireWork(doc);
        return candidates(doc, step == null ? stepAction(doc) : actionOf(step)).stream().map(DmsPeople::toResponse).toList();
    }

    private static DmsAction actionOf(ApprovalStep step) { return step == ApprovalStep.REVIEW ? DmsAction.CHECK : DmsAction.APPROVE; }

    /** The permission the current step of this document needs. */
    private static DmsAction stepAction(Document doc) { return actionOf(doc.currentStep()); }

    /** Everyone who could take this step: not the author, and not someone who did the step before. */
    private List<User> candidates(Document doc, DmsAction action) {
        return people.allowedTo(action).stream()
                .filter(u -> !DocumentWorkflowService.isAuthor(doc, u.getId(), u.getUsername())
                        && !DocumentWorkflowService.hasApproved(doc, u.getId())).toList();
    }

    private static Set<Long> askedNow(Document doc) {
        return DocumentWorkflowService.askedNow(doc).stream().map(DocumentApproval::getApproverId).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    private void requireSomeone(Document doc, DmsAction action, Set<Long> busy, int needed) {
        long free = candidates(doc, action).stream().filter(u -> !busy.contains(u.getId())).count();
        if (free > 0 && free < needed) {
            throw AppException.badRequest("This document needs " + needed + " approvals, but only " + free + (free == 1 ? " person" : " people") + " could give one. Ask an admin to give more people the permission \"" + action.label() + "\".");
        }
        if (free == 0) {
            throw AppException.badRequest("Nobody else has the permission \"" + action.label()
                    + "\", so nobody could take that step. Ask an admin to give it to someone.");
        }
    }

    private List<User> chosen(Document doc, DmsAction action, List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        Map<Long, User> can = candidates(doc, action).stream().collect(Collectors.toMap(User::getId, u -> u));
        return ids.stream().distinct().map(i -> {
            User u = can.get(i);
            if (u == null) throw AppException.badRequest("One of the chosen people can't " + (action == DmsAction.CHECK ? "review" : "approve") + " this version.");
            return u;
        }).toList();
    }

    private User person(Long id) {
        return people.findActive(id).orElseThrow(() -> AppException.badRequest("Choose an active user as owner."));
    }

    private static void setOwner(Document doc, User owner) {
        doc.setOwnerId(owner.getId());
        doc.setOwnerName(DmsPeople.nameOf(owner));
    }

    // ─── Who may do what ──────────────────────────────────────

    private boolean isMine(Document doc) {
        Long me = extractUserId(currentAuth());
        return me != null && (me.equals(doc.getOwnerId()) || me.equals(doc.getAuthorId()));
    }

    private boolean mayWork(Document doc) {
        return permissions.mayWork(doc);
    }

    private void requireWork(Document doc) {
        if (!mayWork(doc)) throw DmsAccess.missing(DmsAction.UPDATE);
    }

    private boolean mayReview(Document doc) {
        return permissions.has(DmsAction.REVIEW) && (isMine(doc) || permissions.has(DmsAction.VIEW_ALL));
    }

    /** What the signed-in person can do with this document now; the screen shows exactly these. */
    private Set<String> actionsFor(Document doc, String newVersionProblem) {
        Set<String> can = new LinkedHashSet<>();
        Long me = extractUserId(currentAuth());
        boolean work = mayWork(doc);
        switch (doc.getStatus()) {
            case DRAFT -> { if (work) can.addAll(List.of("edit", "submit", "withdraw")); if (work && Boolean.TRUE.equals(doc.getWritten())) can.add("write"); if (work && mayTakePdf(doc)) can.add("pdf"); emergency(doc, me, can); }
            case UNDER_REVIEW -> {
                if (permissions.has(stepAction(doc)) && DocumentWorkflowService.isAsked(doc, people.actingFor(me))) {
                    if (!DocumentWorkflowService.isAuthor(doc, me, currentUsername())
                            && !DocumentWorkflowService.hasApproved(doc, me)) can.add("approve");
                    can.add("reject");
                }
                if (work) can.addAll(List.of("approvers", "withdraw"));
                emergency(doc, me, can);
            }
            case APPROVED -> {
                if (permissions.has(DmsAction.PUBLISH)) can.add("publish");
                if (work) can.add("withdraw");
            }
            case EFFECTIVE -> {
                if (mayReview(doc)) can.add("review");
                if (DocumentFiles.isPdf(doc)) can.add(permissions.has(DmsAction.ISSUE_COPY) ? "copy" : "askCopy");
                if (permissions.has(DmsAction.OBSOLETE) || permissions.has(DmsAction.UPDATE) || (me != null && me.equals(doc.getOwnerId()))) can.add("obsolete");
                if (permissions.has(DmsAction.VIEW) || permissions.has(DmsAction.VIEW_ALL)) can.add("askChange");
                if (doc.needsEmergencyCheck() && mayCheckEmergency(doc)) can.add("emergencyCheck");
            }
            default -> { }
        }
        if (newVersionProblem == null && permissions.has(DmsAction.UPLOAD)) can.add("newVersion");
        if (doc.isTerminal()) {
            if (doc.hasFile() && permissions.has(DmsAction.ARCHIVE_DOWNLOAD)) can.add("archive");
        } else {
            if (permissions.has(DmsAction.UPDATE)) can.add("owner");
            if (doc.hasFile() && permissions.has(DmsAction.DOWNLOAD) && !settings.current().downloadOff(doc)) {
                can.add("download");
                if (DocumentFiles.isPdf(doc)) can.add("print");
            }
            if (doc.isEffective() && DocumentFiles.isPdf(doc) && permissions.has(DmsAction.DOWNLOAD_ORIGINAL)) can.add("original");
            if (DocumentFiles.isPdf(doc)) can.add("view");
        }
        if (maySeeSource(doc)) can.add("source");
        if (permissions.maySeeHistory(doc)) can.add("history");
        if (permissions.maySeeCopies(doc)) can.add("copies");
        return can;
    }

    private void emergency(Document doc, Long me, Set<String> can) {
        if (permissions.has(DmsAction.EMERGENCY) && !DocumentWorkflowService.isAuthor(doc, me, currentUsername())) can.add("emergency");
    }

    /** A closed document is kept as long as its type says. */
    private void keep(Document doc) {
        Integer years = types.of(doc.getCategory()).getRetentionYears();
        doc.setRetainUntil(years == null || doc.getClosedOn() == null ? null : doc.getClosedOn().plusYears(years));
    }

    // ─── Small helpers ────────────────────────────────────────

    private void tell(DocumentEvent.Kind kind, Document doc, String note) {
        events.publishEvent(DocumentEvent.of(kind, doc.getId(), extractUserId(currentAuth()), note));
    }

    private static LocalDate today() { return LocalDate.now(ZoneIds.app()); }

    private static LocalDate ifAhead(LocalDate d) { return d != null && d.isAfter(today()) ? d : null; }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    /** True when there is no file but a place where the original is: on paper, or online for an external document. */
    private static boolean withoutFile(MultipartFile file, UploadRequest req, DocumentType type) {
        if (file != null && !file.isEmpty()) return false;
        boolean online = Boolean.TRUE.equals(type.getExternal()) && blankToNull(req.getSourceLink()) != null;
        if (!online && blankToNull(req.getPaperLocation()) == null) {
            throw AppException.badRequest("Choose a file, or enter where the paper original is kept" + (Boolean.TRUE.equals(type.getExternal()) ? " or a link." : "."));
        }
        return true;
    }

    private static void requireDetails(Document doc, DocumentType type) {
        List<String> missing = type.missingIn(doc);
        if (!missing.isEmpty()) throw AppException.badRequest("This document type also needs: " + String.join(", ", missing) + ".");
    }

    /** A written document goes to review without empty sections. */
    private void requireText(Document doc) {
        List<String> empty = texts.emptySections(doc);
        if (!empty.isEmpty()) throw AppException.badRequest("These sections are empty: " + String.join(", ", empty) + ". Write them, or take them out.");
    }

    /** People read, stamp and copy the PDF, so there is one before anybody reviews the document. */
    private void requirePdf(Document doc) {
        if (doc.needsPdf()) throw AppException.badRequest("Add a PDF of \"" + doc.getOriginalFilename() + "\" first. It is what people will read.");
        if (doc.hasFile() && files.cannotBeMarked(doc)) {
            throw AppException.badRequest("This PDF is protected or damaged, so it can't be stamped. Save it without a password or lock, and upload that file.");
        }
    }

    /** Why it can't become effective now, or null. */
    private String releaseProblem(Document doc) {
        if (doc.needsPdf() && !doc.isDraft()) {
            return "This version has no PDF, so it can't become effective. " + (doc.getStatus() == DocumentStatus.UNDER_REVIEW ? "Return it for changes" : "Withdraw it") + " and upload it again with a PDF.";
        }
        return changes.releaseProblem(doc);
    }

    private static void refuseSameFile(List<Document> versions, String checksum) {
        if (checksum == null) return;
        versions.stream().filter(v -> checksum.equals(v.getSha256Checksum()) || checksum.equals(v.getSourceChecksum())).findFirst().ifPresent(v -> {
            throw AppException.conflict("This is the same file as version " + v.getVersion() + ".");
        });
    }

    private void refuseSimilar(String title, String checksum) {
        documentRepository.findSimilar(title.trim().toLowerCase(java.util.Locale.ROOT), checksum == null ? "-" : checksum).stream().findFirst().ifPresent(d -> {
            throw AppException.conflict((checksum != null && (checksum.equals(d.getSha256Checksum()) || checksum.equals(d.getSourceChecksum())) ? "This file is already in the DMS" : "A document with this title already exists")
                    + (accessService.canRead(d) ? ": " + d.getDocNumber() + " v" + d.getVersion() + ", " + d.getTitle() + "." : "."));
        });
    }

    public static void checkDetails(LocalDate effective, LocalDate review, LocalDate expiry,
                                     com.qms.module.dms.enums.AccessLevel level, String department) {
        if (review != null && !review.isAfter(today())) throw AppException.badRequest("The review date must be in the future.");
        if (expiry != null && !expiry.isAfter(today())) throw AppException.badRequest("The expiry date must be in the future.");
        if (expiry != null && effective != null && !expiry.isAfter(effective)) {
            throw AppException.badRequest("The expiry date must be after the effective date.");
        }
        if (level == com.qms.module.dms.enums.AccessLevel.RESTRICTED && blankToNull(department) == null) {
            throw AppException.badRequest("A restricted document needs a department: only that department can open it.");
        }
    }

    // ─── Download ─────────────────────────────────────────────

    /**
     * Hands out the file. An effective PDF is marked UNCONTROLLED COPY unless the
     * original is asked for, which needs its own permission; a version in progress
     * is only unmarked for the people who write it. Other file types can't be marked.
     *
     * @param kind MARKED (ordinary download), ORIGINAL, VIEW to read it on screen, or PRINT
     */
    @Audited(action = AuditAction.DOWNLOAD, module = AuditModule.DOCUMENT,
             entityType = "Document", entityIdArgIndex = 0,
             captureNewValue = false, captureOldValue = false,
             description = "Document file downloaded")
    @Transactional
    public ResponseEntity<byte[]> download(Long id, DocumentDownloadLog.Kind kind, HttpServletRequest request) {
        Document doc = findReadableById(id);
        requireFile(doc);
        if (kind == DocumentDownloadLog.Kind.SOURCE) return source(doc, request);
        boolean print = kind == DocumentDownloadLog.Kind.PRINT;
        boolean view = kind == DocumentDownloadLog.Kind.VIEW, pdf = DocumentFiles.isPdf(doc);
        if (view) {
            if (!pdf) throw AppException.badRequest("Only PDF documents can be read on screen.");
        } else {
            if (print && !pdf) throw AppException.badRequest("Only PDF documents can be printed from here. Download the file instead.");
            permissions.require(kind == DocumentDownloadLog.Kind.ORIGINAL ? DmsAction.DOWNLOAD_ORIGINAL : DmsAction.DOWNLOAD);
            if (kind != DocumentDownloadLog.Kind.ORIGINAL && settings.current().downloadOff(doc)) {
                throw AppException.forbidden(pdf ? "This document can't be downloaded. Read it on screen, or ask for a controlled copy."
                        : "This document can't be downloaded. Ask document control for a copy.");
            }
        }
        if (doc.isTerminal()) {
            throw AppException.badRequest("Cannot download a " + doc.getStatus() + " document");
        }

        boolean mark = pdf && (view || kind != DocumentDownloadLog.Kind.ORIGINAL && (doc.isEffective() || !mayWork(doc)));
        byte[] bytes = mark ? files.marked(doc, currentUsername()) : files.unmarked(doc);
        DocumentDownloadLog.Kind given = view || print ? kind : mark ? DocumentDownloadLog.Kind.MARKED : DocumentDownloadLog.Kind.ORIGINAL;
        AuditContextHolder.set(AuditContext.builder().description(switch (given) {
            case VIEW -> "Read on screen: ";
            case PRINT -> "Uncontrolled copy printed: ";
            case MARKED -> doc.isEffective() ? "Uncontrolled copy downloaded: " : "Marked file downloaded: ";
            default -> "Original file downloaded: ";
        } + doc.getDocNumber() + " v" + doc.getVersion()).build());
        HttpHeaders ack = readingHeader(doc, recordDownload(doc, given, request));
        if (!view) documentRepository.incrementDownloadCount(id);
        String name = mark && doc.isEffective() ? doc.getDocNumber() + "_v" + doc.getVersion() + "_UNCONTROLLED.pdf" : doc.getOriginalFilename();
        return DocumentFiles.answer(bytes, name, doc.getMimeType(), view || print, ack);
    }

    private boolean maySeeSource(Document doc) {
        return doc.hasSource() && !doc.isTerminal() && (mayWork(doc) || permissions.has(DmsAction.DOWNLOAD_ORIGINAL));
    }

    /** The Word, Excel, … file behind the PDF, for the people who write the next version. */
    private ResponseEntity<byte[]> source(Document doc, HttpServletRequest request) {
        if (!doc.hasSource()) throw AppException.badRequest("This version has no source file.");
        if (doc.isTerminal()) throw AppException.badRequest("This version is closed. Use the source file of the current one.");
        if (!maySeeSource(doc)) throw DmsAccess.missing(DmsAction.UPDATE, DmsAction.DOWNLOAD_ORIGINAL);
        byte[] bytes = files.source(doc);
        recordDownload(doc, DocumentDownloadLog.Kind.SOURCE, request);
        AuditContextHolder.set(AuditContext.builder().description("Source file downloaded: " + doc.getDocNumber() + " v" + doc.getVersion()).build());
        return DocumentFiles.answer(bytes, doc.getSourceFilename(), doc.getSourceMimeType(), false, new HttpHeaders());
    }

    // ─── Archived override download (UR-08, Phase 4 Stage 8G) ─────
    //
    // Hands out a superseded, obsolete or withdrawn version, for example to an
    // auditor. Needs its own permission and a reason; like every change it is
    // signed (X-ESign-Token), and it gets its own log row.
    @Audited(action = AuditAction.DOWNLOAD, module = AuditModule.DOCUMENT,
             entityType = "Document", entityIdArgIndex = 0,
             captureNewValue = false, captureOldValue = false,
             description = "Archived document downloaded (admin override)")
    @Transactional
    public ResponseEntity<byte[]> downloadArchived(Long id,
                                                                 String reason,
                                                                 HttpServletRequest request) {
        Document doc = findReadableById(id);

        permissions.require(DmsAction.ARCHIVE_DOWNLOAD);
        if (!doc.isTerminal()) {
            throw AppException.badRequest(
                    "Archived override is only for SUPERSEDED / OBSOLETE / WITHDRAWN documents."
                    + " Current status: " + doc.getStatus() + " — use the standard download.");
        }
        requireFile(doc);
        if (reason == null || reason.isBlank()) {
            throw AppException.badRequest("A written reason is required for archived access.");
        }

        // Only a PDF can say on its pages that it is old, and a locked one can't: the file name always does.
        String status = doc.getStatus().name();
        byte[] marked = null;
        if (doc.isPdf()) try { marked = files.closed(doc, currentUsername()); } catch (AppException ex) {
            log.warn("Old version {} v{} could not be marked: {}", doc.getDocNumber(), doc.getVersion(), ex.getMessage());
        }
        AuditContextHolder.set(AuditContext.builder().description("Old version downloaded" + (marked == null ? " without a mark on its pages" : "") + ": "
                + doc.getDocNumber() + " v" + doc.getVersion() + ". Reason: " + reason).build());

        // Persist the dedicated override log.
        Authentication auth = currentAuth();
        String forwarded = request != null ? request.getHeader("X-Forwarded-For") : null;
        String ip = forwarded != null ? forwarded.split(",")[0].trim()
                : (request != null ? request.getRemoteAddr() : null);
        String ua = request != null ? request.getHeader("User-Agent") : null;
        if (ua != null && ua.length() > 500) ua = ua.substring(0, 500);

        com.qms.module.dms.entity.ArchivedDownloadLog logRow =
                com.qms.module.dms.entity.ArchivedDownloadLog.builder()
                        .documentId(doc.getId())
                        .docNumber(doc.getDocNumber())
                        .version(doc.getVersion())
                        .status(doc.getStatus().name())
                        .userId(extractUserId(auth))
                        .username(auth != null ? auth.getName() : "ANONYMOUS")
                        .reason(reason)
                        .ipAddress(ip)
                        .userAgent(ua)
                        .build();
        archivedDownloadLogRepository.save(logRow);

        log.warn("UR-08 override: {} v{} (status={}) pulled by {} — reason='{}'",
                doc.getDocNumber(), doc.getVersion(), doc.getStatus(),
                auth != null ? auth.getName() : "ANON", reason);

        if (marked != null) {
            return DocumentFiles.answer(marked, doc.getDocNumber() + "_v" + doc.getVersion() + "_" + status + ".pdf", doc.getMimeType(), false, new HttpHeaders());
        }
        return DocumentFiles.answer(files.unmarked(doc), status + "_" + doc.getOriginalFilename(), doc.getMimeType(), false, new HttpHeaders());
    }

    /** The signed-in person confirms they have read and understood the version they downloaded. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT,
             entityType = "Document", captureNewValue = false, captureOldValue = false,
             description = "Controlled document read and understood")
    @Transactional
    public void acknowledge(Long downloadLogId) {
        Long userId = extractUserId(currentAuth());
        DocumentDownloadLog entry = downloadLogRepository
                .findByIdAndUserId(downloadLogId, userId)
                .orElseThrow(() -> AppException.notFound("Download record", downloadLogId));
        AuditContextHolder.set(AuditContext.builder()
                .entityId(entry.getDocumentId())
                .description("Read and understood: " + entry.getDocNumber() + " v" + entry.getVersion())
                .build());
        if (Boolean.TRUE.equals(entry.getAcknowledged())) return;
        entry.setAcknowledged(true);
        entry.setAcknowledgedAt(LocalDateTime.now());
        downloadLogRepository.save(entry);
        reading.confirm(entry.getDocumentId(), userId, entry.getAcknowledgedAt());
    }

    /** My downloads of the document itself; stamped copies are issued to others and need no reading. */
    private List<DocumentDownloadLog> readingsOf(Long documentId, Long userId) {
        return downloadLogRepository.findByDocumentAndUser(documentId, userId).stream().filter(DocumentDownloadLog::isReading).toList();
    }

    /** Effective controlled documents ask each reader to confirm they read them; other ones, and approved ones, ask the people on the reading list. */
    private boolean needsReading(Document doc, Long userId) {
        return doc.isEffective() && Boolean.TRUE.equals(doc.getIsControlled()) || reading.wasAsked(doc.getId(), userId);
    }

    private static LocalDateTime acknowledgedAt(List<DocumentDownloadLog> logs) {
        return logs.stream().map(DocumentDownloadLog::getAcknowledgedAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
    }

    /** Names the download to confirm, unless nothing needs confirming or this person already did. */
    private HttpHeaders readingHeader(Document doc, DocumentDownloadLog entry) {
        HttpHeaders headers = new HttpHeaders();
        if (needsReading(doc, entry.getUserId()) && entry.getUserId() != null
                && acknowledgedAt(readingsOf(doc.getId(), entry.getUserId())) == null) {
            headers.set("X-Download-Log-Id", String.valueOf(entry.getId()));
        }
        return headers;
    }

    /**
     * Why a new version cannot be started from this document, or null when it can.
     * One version is worked on at a time; the effective one stays live meanwhile.
     */
    private static String newVersionProblem(Document doc, List<Document> versions) {
        for (Document v : versions) {
            if (v.getStatus() == DocumentStatus.DRAFT || v.getStatus() == DocumentStatus.UNDER_REVIEW
                    || v.getStatus() == DocumentStatus.APPROVED) {
                return "Version " + v.getVersion() + " is still in progress. Finish or withdraw it first.";
            }
        }
        // newest first; withdrawn versions do not count
        boolean newest = versions.stream().filter(v -> v.getStatus() != DocumentStatus.WITHDRAWN)
                .findFirst().map(v -> v.getId().equals(doc.getId())).orElse(false);
        boolean allowed = switch (doc.getStatus()) {
            case EFFECTIVE -> true;
            case REJECTED -> newest;
            // Superseded with nothing live after it (its replacement was withdrawn).
            case SUPERSEDED -> newest && versions.stream().noneMatch(Document::isEffective);
            default -> false;
        };
        return allowed ? null : "A new version can only be started from the current version of a document.";
    }

    // ─── Stats dashboard ──────────────────────────────────────

    public DocumentStatsResponse getStats() {
        permissions.require(DmsAction.VIEW_ALL);
        LocalDate today = LocalDate.now();
        LocalDate warningDate = today.plusDays(expiryWarningDays);

        List<Document> expiringSoon = documentRepository.findExpiringSoon(today, warningDate)
                .stream().filter(accessService::canRead).toList();
        List<Document> dueForReview = documentRepository.findDueForReview(today, warningDate)
                .stream().filter(accessService::canRead).toList();
        List<Document> expired      = documentRepository.findExpired(today);

        return DocumentStatsResponse.builder()
                .generatedAt(LocalDateTime.now())
                .draftCount(documentRepository.countByStatusAndIsDeletedFalse(DocumentStatus.DRAFT))
                .underReviewCount(documentRepository.countByStatusAndIsDeletedFalse(DocumentStatus.UNDER_REVIEW))
                .approvedCount(documentRepository.countByStatusAndIsDeletedFalse(DocumentStatus.APPROVED))
                .effectiveCount(documentRepository.countByStatusAndIsDeletedFalse(DocumentStatus.EFFECTIVE))
                .obsoleteCount(documentRepository.countByStatusAndIsDeletedFalse(DocumentStatus.OBSOLETE))
                .totalCount(documentRepository.countByStatusAndIsDeletedFalse(DocumentStatus.EFFECTIVE)
                        + documentRepository.countByStatusAndIsDeletedFalse(DocumentStatus.DRAFT))
                .expiringSoonCount(expiringSoon.size())
                .expiredCount(expired.size())
                .dueForReviewCount(dueForReview.size())
                .expiringSoon(expiringSoon.stream().map(this::toResponse).toList())
                .dueForReview(dueForReview.stream().map(this::toResponse).toList())
                .build();
    }

    // ─── Helpers ──────────────────────────────────────────────

    private Document findById(Long id) {
        return documentRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Document", id));
    }

    /** Like {@link #findById} but 404s when the caller may not read the document. */
    private Document findReadableById(Long id) {
        return accessService.requireReadable(findById(id));
    }

    private static void requireFile(Document doc) {
        if (!doc.hasFile()) throw AppException.badRequest(doc.getPaperLocation() != null ? "This document is kept on paper: " + doc.getPaperLocation() + "." : "This document has no file here. Open its link instead.");
    }

    private DocumentDownloadLog recordDownload(Document doc, DocumentDownloadLog.Kind kind, HttpServletRequest request) {
        Authentication auth = currentAuth();
        String forwarded = request != null ? request.getHeader("X-Forwarded-For") : null;
        String ip = forwarded != null ? forwarded.split(",")[0].trim()
                : (request != null ? request.getRemoteAddr() : null);

        DocumentDownloadLog entry = DocumentDownloadLog.builder()
                .documentId(doc.getId())
                .docNumber(doc.getDocNumber())
                .version(doc.getVersion())
                .userId(extractUserId(auth))
                .username(auth != null ? auth.getName() : "ANONYMOUS")
                .ipAddress(ip)
                .userAgent(request != null ? request.getHeader("User-Agent") : null)
                .kind(kind)
                .acknowledged(!Boolean.TRUE.equals(doc.getIsControlled()) && reading.openFor(doc.getId(), extractUserId(auth)).isEmpty())
                .build();
        return downloadLogRepository.save(entry);
    }

    private Authentication currentAuth() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    /**
     * Helper used by the stamped-download path. The PdfWatermark we
     * compose with wants the display name; this returns the signed-in
     * username (never null — "SYSTEM" is the fallback).
     */
    private String currentUsername() {
        Authentication auth = currentAuth();
        return auth != null && auth.getName() != null ? auth.getName() : "SYSTEM";
    }

    private Long extractUserId(Authentication auth) {
        if (auth == null) return null;
        if (auth.getPrincipal() instanceof com.qms.security.UserPrincipal principal) {
            return principal.getId();
        }
        return null;
    }

    private Set<DocumentStatus> allowedTransitions(DocumentStatus current) {
        return switch (current) {
            case DRAFT        -> Set.of(DocumentStatus.UNDER_REVIEW, DocumentStatus.WITHDRAWN);
            case UNDER_REVIEW -> Set.of(DocumentStatus.APPROVED, DocumentStatus.REJECTED, DocumentStatus.WITHDRAWN);
            case APPROVED     -> Set.of(DocumentStatus.EFFECTIVE, DocumentStatus.WITHDRAWN);
            case EFFECTIVE    -> Set.of(DocumentStatus.OBSOLETE);
            default           -> Set.of();
        };
    }

    // ─── Mapping ──────────────────────────────────────────────

    private DocumentResponse toResponse(Document doc) {
        return DocumentResponse.builder()
                .id(doc.getId())
                .docNumber(doc.getDocNumber())
                .version(doc.getVersion())
                .fullVersion(doc.getFullVersion())
                .majorVersion(doc.getMajorVersion())
                .minorVersion(doc.getMinorVersion())
                .title(doc.getTitle())
                .description(doc.getDescription())
                .category(doc.getCategory())
                .status(doc.getStatus())
                .accessLevel(doc.getAccessLevel())
                .department(doc.getDepartment())
                .tags(doc.getTags())
                .site(doc.getSite()).process(doc.getProcess()).riskLevel(doc.getRiskLevel())
                .retentionCategory(doc.getRetentionCategory())
                .closedOn(doc.getClosedOn()).retainUntil(doc.getRetainUntil()).archivedAt(doc.getArchivedAt()).archivedByName(doc.getArchivedByName())
                .paperLocation(doc.getPaperLocation()).hasFile(doc.hasFile()).written(Boolean.TRUE.equals(doc.getWritten()))
                .publisher(doc.getPublisher()).edition(doc.getEdition()).sourceLink(doc.getSourceLink())
                .temporary(Boolean.TRUE.equals(doc.getTemporary()))
                .emergencyReason(doc.getEmergencyReason()).emergencyByName(doc.getEmergencyByName())
                .emergencyCheckBy(doc.needsEmergencyCheck() ? doc.getEmergencyCheckBy() : null)
                .step(doc.getStatus() == DocumentStatus.UNDER_REVIEW ? doc.currentStep() : null)
                .stepDueOn(doc.getStatus() == DocumentStatus.UNDER_REVIEW ? doc.getStepDueOn() : null)
                .ownerId(doc.getOwnerId())
                .ownerName(doc.getOwnerName())
                .authorId(doc.getAuthorId())
                .authorName(doc.getAuthorName())
                .originalFilename(doc.getOriginalFilename())
                .mimeType(doc.getMimeType())
                .fileSizeBytes(doc.getFileSizeBytes())
                .fileSizeHuman(doc.hasFile() ? humanReadableSize(doc.getFileSizeBytes()) : null)
                .sha256Checksum(doc.getSha256Checksum())
                .sourceFilename(doc.getSourceFilename()).sourceSizeHuman(doc.hasSource() ? humanReadableSize(doc.getSourceSizeBytes()) : null).needsPdf(doc.needsPdf())
                .effectiveDate(doc.getEffectiveDate())
                .expiryDate(doc.getExpiryDate())
                .reviewDate(doc.getReviewDate())
                .publishedAt(doc.getPublishedAt())
                .obsoletedAt(doc.getObsoletedAt())
                .approvedById(doc.getApprovedById())
                .approvedByName(doc.getApprovedByName())
                .approvedAt(doc.getApprovedAt())
                .approvalComments(doc.getApprovalComments())
                .rejectionReason(doc.getRejectionReason())
                .parentId(doc.getParentId())
                .changeSummary(doc.getChangeSummary())
                .isControlled(doc.getIsControlled())
                .downloadCount(doc.getDownloadCount())
                .downloadOff(settings.current().downloadOff(doc))
                .expired(doc.isExpired())
                .expiringSoon(doc.isExpiringSoon(expiryWarningDays))
                .allowedTransitions(allowedTransitions(doc.getStatus()))
                .createdAt(doc.getCreatedAt())
                .updatedAt(doc.getUpdatedAt())
                .createdBy(doc.getCreatedBy())
                .updatedBy(doc.getUpdatedBy())
                .disabled(Boolean.TRUE.equals(doc.getIsDeleted()))
                .scheduled(doc.isScheduled())
                .submittedAt(doc.getSubmittedAt()).submittedByName(doc.getSubmittedByName())
                .submissionComment(doc.getSubmissionComment()).closingReason(doc.getClosingReason())
                .build();
    }

    private ApprovalResponse toApprovalResponse(DocumentApproval a) {
        return ApprovalResponse.builder()
                .id(a.getId()).approverId(a.getApproverId()).approverName(a.getApproverName())
                .approverRole(a.getApproverRole()).decision(a.getDecision())
                .comments(a.getComments()).decidedAt(a.getDecidedAt())
                .reviewCycle(a.getReviewCycle()).step(a.getStep()).decidedByName(a.getDecidedByName()).createdAt(a.getCreatedAt())
                .build();
    }

    private String humanReadableSize(Long bytes) {
        if (bytes == null) return "0 B";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
