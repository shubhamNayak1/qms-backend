package com.qms.module.dms.copy;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.response.PageResponse;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.dms.access.*;
import com.qms.module.dms.design.Receipt;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentDownloadLog;
import com.qms.module.dms.enums.DocumentCopyType;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.DocumentDownloadLogRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.dms.service.DocumentFiles;
import com.qms.module.user.entity.User;
import com.qms.security.UserPrincipal;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** The copy register: issue, hand over, recall and account for every copy. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CopyService {

    private static final Set<CopyStatus> OPEN = EnumSet.of(CopyStatus.ISSUED, CopyStatus.RECALLED);

    private final DocumentCopyRepository        copies;
    private final CopyEventRepository           history;
    private final CopyRequestRepository         requests;
    private final DmsSettingsRepository         settings;
    private final DocumentRepository            documents;
    private final DocumentDownloadLogRepository downloads;
    private final DocumentAccessService         access;
    private final DmsAccess                     permissions;
    private final DmsPeople                     people;
    private final DocumentFiles                 files;
    private final Receipt                       receipts;
    private final ApplicationEventPublisher     events;

    /** @param file null when the copy is electronic: its keeper opens it in the DMS */
    public record Issued(byte[] file, String name) {}

    // ── Issue ────────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public Issued issue(Long documentId, CopyDtos.Issue req) {
        permissions.require(DmsAction.ISSUE_COPY);
        Document doc = readable(documentId);
        if (!doc.isEffective()) throw AppException.badRequest("Copies can only be issued of an effective document.");
        if (!DocumentFiles.isPdf(doc)) throw AppException.badRequest("Only PDF documents can be stamped.");
        if (req.type() == DocumentCopyType.MASTER) permissions.require(DmsAction.DOWNLOAD_ORIGINAL);
        boolean certified = req.type() == DocumentCopyType.CERTIFIED;
        if (certified) {
            permissions.require(DmsAction.CERTIFY);
            if (blankToNull(req.statement()) == null) throw AppException.badRequest("Write what you certify.");
        }
        LocalDate today = today();
        if (req.type() == DocumentCopyType.REFERENCE && req.expiresOn() == null) throw AppException.badRequest("Enter the last day of the reference copy.");
        if (req.expiresOn() != null && !req.expiresOn().isAfter(today)) throw AppException.badRequest("The last day must be in the future.");
        DocumentCopy.Medium medium = req.medium() == null ? DocumentCopy.Medium.PRINTED : req.medium();
        int quantity = req.quantity() == null ? 1 : req.quantity();
        DocumentCopy base = DocumentCopy.builder().documentId(doc.getId()).docNumber(doc.getDocNumber()).version(doc.getVersion())
                .type(req.type()).medium(medium).reason(req.reason().trim()).expiresOn(req.expiresOn())
                .statement(certified ? req.statement().trim() : null).sourceChecksum(certified ? doc.getSha256Checksum() : null).build();
        setKeeper(base, req.keeper());
        if (medium == DocumentCopy.Medium.ELECTRONIC) {
            if (base.getCustodianId() == null) throw AppException.badRequest("An electronic copy goes to a user of the DMS. Choose the person.");
            if (quantity > 1) throw AppException.badRequest("One electronic copy per person is enough.");
        }
        CopyRequest asked = req.requestId() == null ? null : openRequest(req.requestId());
        if (asked != null && !asked.getDocumentId().equals(documentId)) throw AppException.badRequest("This request is for another document.");

        List<DocumentCopy> made = create(base, quantity, null);
        if (asked != null) decide(asked, CopyRequest.Status.ISSUED, numbers(made));
        logDownload(doc);
        audit(doc.getId(), req.type().label() + " issued: " + numbers(made) + (base.place().isBlank() ? "" : " to " + base.place()) + ". Reason: " + base.getReason());
        return file(doc, made);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false)
    @Transactional
    public Issued replace(Long copyId, CopyDtos.Replace req) {
        DocumentCopy old = managed(copyId);
        if (!old.getStatus().open()) throw closed(old);
        Document doc = readable(old.getDocumentId());
        if (!doc.isEffective()) throw AppException.badRequest("Version " + old.getVersion() + " is no longer effective. Close this copy and issue one of the current version.");
        if (old.getType() == DocumentCopyType.CERTIFIED) permissions.require(DmsAction.CERTIFY);
        if (past(old)) throw AppException.badRequest("The time of this copy is over. Issue a new one.");
        finish(old, req.outcome(), req.reason());
        DocumentCopy next = create(old.toBuilder().id(null).receivedAt(null).recalledAt(null).recallReason(null).returnBy(null)
                .closedAt(null).closedByName(null).closingNote(null).printCount(1).reason(req.reason().trim()).build(), 1, old.getId()).get(0);
        record(old, "REPLACED", "By " + next.getCopyNumber());
        logDownload(doc);
        audit(doc.getId(), "Copy " + old.getCopyNumber() + " (" + old.getStatus().label().toLowerCase(Locale.ROOT) + ") replaced by "
                + next.getCopyNumber() + ". Reason: " + req.reason());
        return file(doc, List.of(next));
    }

    /** The same copy on paper again, for example after a paper jam. The number stays and the reprint is counted. */
    @Audited(action = AuditAction.DOWNLOAD, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false, captureOldValue = false)
    @Transactional
    public Issued reprint(Long copyId, CopyDtos.Reprint req) {
        DocumentCopy c = managed(copyId);
        Document doc = readable(c.getDocumentId());
        if (!actions(c, doc).contains("reprint")) throw AppException.badRequest("This copy can't be printed again. Only a printed copy in use, of an effective version, can.");
        c.setPrintCount(c.getPrintCount() + 1);
        copies.saveAndFlush(c);
        String what = "Reprint " + (c.getPrintCount() - 1) + ". Reason: " + req.reason().trim();
        record(c, "REPRINTED", what);
        logDownload(doc);
        audit(doc.getId(), "Copy " + c.getCopyNumber() + " printed again. " + what);
        return file(doc, List.of(c));
    }

    private boolean past(DocumentCopy c) { return c.getExpiresOn() != null && !c.getExpiresOn().isAfter(today()); }

    private List<DocumentCopy> create(DocumentCopy base, int quantity, Long replaces) {
        copies.lockNumbers(base.getDocNumber());
        int last = copies.lastNumber(base.getDocNumber(), base.getType());
        List<DocumentCopy> made = new ArrayList<>();
        for (int i = 1; i <= quantity; i++) {
            DocumentCopy c = copies.save(base.toBuilder().sequenceNo(last + i).replacesId(replaces)
                    .copyNumber(base.getDocNumber() + "/" + base.getType().prefix() + "-" + String.format("%03d", last + i))
                    .checkCode(UUID.randomUUID().toString().replace("-", "").substring(0, 20))
                    .status(CopyStatus.ISSUED).issuedById(myId()).issuedByName(myName()).issuedAt(ZoneIds.nowApp()).build());
            record(c, "ISSUED", c.getReason());
            made.add(c);
        }
        tellKeeper(DocumentEvent.Kind.COPY_ISSUED, made, numbers(made));
        return made;
    }

    private Issued file(Document doc, List<DocumentCopy> made) {
        if (made.get(0).getMedium() == DocumentCopy.Medium.ELECTRONIC) return new Issued(null, null);
        return new Issued(files.copies(doc, made), numbers(made).replaceAll("[^A-Za-z0-9.-]+", "_") + ".pdf");
    }

    /** An electronic copy, opened by its keeper. */
    @Audited(action = AuditAction.DOWNLOAD, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false, captureOldValue = false)
    @Transactional
    public Issued open(Long copyId) {
        DocumentCopy c = find(copyId);
        if (!actions(c, null).contains("open")) throw AppException.badRequest("This copy can't be opened.");
        Document doc = documents.findById(c.getDocumentId()).orElseThrow(() -> AppException.notFound("Document", c.getDocumentId()));
        record(c, "OPENED", null);
        logDownload(doc);
        audit(doc.getId(), "Electronic copy opened: " + c.getCopyNumber());
        return new Issued(files.copy(doc, c), c.getCopyNumber().replace('/', '_') + ".pdf");
    }

    // ── Life of a copy ───────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false)
    @Transactional
    public CopyDtos.Copy receive(Long copyId) {
        DocumentCopy c = find(copyId);
        if (!isKeeper(c)) throw AppException.forbidden("Only the person who keeps this copy confirms it.");
        if (c.getReceivedAt() != null || c.getStatus() != CopyStatus.ISSUED) throw AppException.badRequest("There is nothing to confirm for this copy.");
        c.setReceivedAt(ZoneIds.nowApp());
        record(c, "RECEIVED", null);
        audit(c.getDocumentId(), "Copy " + c.getCopyNumber() + " received by " + c.getCustodianName());
        return response(copies.save(c));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false)
    @Transactional
    public CopyDtos.Copy transfer(Long copyId, CopyDtos.Transfer req) {
        DocumentCopy c = managed(copyId);
        if (c.getStatus() != CopyStatus.ISSUED) throw AppException.badRequest("Only a copy in use can be handed over.");
        String before = c.place();
        setKeeper(c, req.keeper());
        if (c.getMedium() == DocumentCopy.Medium.ELECTRONIC && c.getCustodianId() == null) {
            throw AppException.badRequest("An electronic copy goes to a user of the DMS. Choose the person.");
        }
        if (c.place().equals(before)) throw AppException.badRequest("The copy is already there.");
        c.setReceivedAt(null);
        String what = "From " + (before.isBlank() ? "nobody" : before) + " to " + c.place() + ". Reason: " + req.reason().trim();
        record(c, "TRANSFERRED", what);
        tellKeeper(DocumentEvent.Kind.COPY_ISSUED, List.of(c), c.getCopyNumber());
        audit(c.getDocumentId(), "Copy " + c.getCopyNumber() + " handed over. " + what);
        return response(copies.save(c));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false)
    @Transactional
    public CopyDtos.Copy recall(Long copyId, CopyDtos.Recall req) {
        DocumentCopy c = managed(copyId);
        if (c.getStatus() != CopyStatus.ISSUED) throw AppException.badRequest("Only a copy in use can be recalled.");
        if (req.returnBy() != null && req.returnBy().isBefore(today())) throw AppException.badRequest("The return date can't be in the past.");
        pull(List.of(c), req.reason().trim(), req.returnBy());
        audit(c.getDocumentId(), "Copy " + c.getCopyNumber() + " recalled. Reason: " + req.reason());
        return response(c);
    }

    /** Recalls every copy in use of a version, for example because a new one is effective. Returns how many. */
    @Transactional
    public int recallAll(Document doc, String reason) {
        List<DocumentCopy> out = copies.findByDocumentIdAndStatusIn(doc.getId(), Set.of(CopyStatus.ISSUED)).stream()
                .filter(c -> c.getType() != DocumentCopyType.CERTIFIED).toList();   // it certifies this version, whatever comes later
        pull(out, reason, null);
        return out.size();
    }

    /** Called daily: reference copies whose last day has passed must come back. */
    @Transactional
    public int recallExpired(LocalDate today) {
        List<DocumentCopy> out = copies.findByStatusAndExpiresOnBefore(CopyStatus.ISSUED, today);
        pull(out, "The last day of this copy has passed", null);
        return out.size();
    }

    private void pull(List<DocumentCopy> list, String reason, LocalDate returnBy) {
        LocalDate by = returnBy != null ? returnBy : today().plusDays(settings.current().getCopyReturnDays());
        list.forEach(c -> {
            c.setStatus(CopyStatus.RECALLED);
            c.setRecalledAt(ZoneIds.nowApp());
            c.setRecallReason(reason);
            c.setReturnBy(by);
            copies.save(c);
            record(c, "RECALLED", reason + ". Return by " + by);
        });
        list.stream().collect(Collectors.groupingBy(c -> List.of(c.getDocumentId(), String.valueOf(c.getCustodianId())))).values()
                .forEach(same -> tellKeeper(DocumentEvent.Kind.COPY_RECALLED, same,
                        numbers(same) + ". " + reason + ". Return or destroy by " + by));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false)
    @Transactional
    public CopyDtos.Copy close(Long copyId, CopyDtos.Close req) {
        DocumentCopy c = find(copyId);
        boolean keeperMay = isKeeper(c) && c.getStatus() == CopyStatus.RECALLED && req.outcome() != CopyStatus.VOID;
        if (!keeperMay) permissions.require(DmsAction.ISSUE_COPY);
        if (!c.getStatus().open()) throw closed(c);
        finish(c, req.outcome(), req.note());
        audit(c.getDocumentId(), "Copy " + c.getCopyNumber() + ": " + req.outcome().label().toLowerCase(Locale.ROOT) + ". " + req.note());
        return response(c);
    }

    private void finish(DocumentCopy c, CopyStatus outcome, String note) {
        if (outcome.open()) throw AppException.badRequest("Choose returned, destroyed, lost or void.");
        c.setStatus(outcome);
        c.setClosedAt(ZoneIds.nowApp());
        c.setClosedByName(myName());
        c.setClosingNote(note.trim());
        copies.save(c);
        record(c, outcome.name(), note.trim());
    }

    // ── Register ─────────────────────────────────────────────

    /** @param show open, recalled, overdue, closed or null for all */
    public PageResponse<CopyDtos.Copy> register(String show, DocumentCopyType type, String text, int page, int size) {
        requireRegister();
        Specification<DocumentCopy> spec = (root, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (type != null) all.add(cb.equal(root.get("type"), type));
            if (show != null) switch (show) {
                case "open"     -> all.add(root.get("status").in(OPEN));
                case "closed"   -> all.add(cb.not(root.get("status").in(OPEN)));
                case "recalled" -> all.add(cb.equal(root.get("status"), CopyStatus.RECALLED));
                case "overdue"  -> { all.add(cb.equal(root.get("status"), CopyStatus.RECALLED)); all.add(cb.lessThan(root.get("returnBy"), today())); }
                default -> throw AppException.badRequest("Unknown filter: " + show);
            }
            if (text != null && !text.isBlank()) {
                String like = "%" + text.trim().toLowerCase(Locale.ROOT) + "%";
                all.add(cb.or(java.util.stream.Stream.of("copyNumber", "custodianName", "department", "location")
                        .map(f -> cb.like(cb.lower(root.get(f)), like)).toArray(Predicate[]::new)));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
        return PageResponse.of(copies.findAll(spec, PageRequest.of(page, Math.min(size, 200), Sort.by("id").descending())).map(this::response));
    }

    public List<CopyDtos.Copy> mine() {
        return copies.findByCustodianIdOrderByIdDesc(myId()).stream().map(this::response).toList();
    }

    public List<CopyDtos.Copy> ofDocument(Long documentId) {
        Document doc = readable(documentId);
        if (!permissions.maySeeCopies(doc)) throw DmsAccess.missing(DmsAction.ISSUE_COPY, DmsAction.VIEW_ALL);
        return copies.findByDocumentIdOrderByIdDesc(documentId).stream().map(this::response).toList();
    }

    public List<CopyEvent> historyOf(Long copyId) {
        DocumentCopy c = find(copyId);
        if (!isKeeper(c)) requireRegister();
        return history.findByCopyIdOrderByAtAscIdAsc(copyId);
    }

    /** A paper to sign for a step in the life of a copy: handed out, handed over, returned, destroyed … */
    @Audited(action = AuditAction.DOWNLOAD, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false, captureOldValue = false)
    @Transactional
    public Issued receipt(Long copyId, Long stepId) {
        DocumentCopy c = find(copyId);
        List<CopyEvent> steps = historyOf(copyId);
        int at = java.util.stream.IntStream.range(0, steps.size()).filter(i -> steps.get(i).getId().equals(stepId)).findFirst()
                .orElseThrow(() -> AppException.notFound("Step", stepId));
        CopyEvent e = steps.get(at);
        if (!RECEIPTS.containsKey(e.getAction())) throw AppException.badRequest("There is no receipt for this step.");
        // The keeper confirms in the application, until the copy goes to somebody else.
        CopyEvent received = steps.stream().skip(at + 1).takeWhile(s -> !Set.of("TRANSFERRED", "REPLACED").contains(s.getAction()))
                .filter(s -> s.getAction().equals("RECEIVED")).findFirst().orElse(null);
        boolean moved = steps.stream().skip(at + 1).anyMatch(s -> s.getAction().equals("TRANSFERRED"));
        String place = e.getPlace() != null ? e.getPlace() : moved ? null : c.place();
        Document doc = documents.findById(c.getDocumentId()).orElseThrow(() -> AppException.notFound("Document", c.getDocumentId()));

        List<String[]> facts = new ArrayList<>();
        fact(facts, "Copy number", c.getCopyNumber());
        fact(facts, "Type", c.getType().label() + (c.getMedium() == DocumentCopy.Medium.PRINTED ? ", printed" : ", electronic"));
        fact(facts, "Document", c.getDocNumber() + ", version " + c.getVersion());
        fact(facts, "Title", isKeeper(c) || access.canSeeTitle(doc) ? doc.getTitle() : "Protected document");
        fact(facts, "Keeper and place", place);
        fact(facts, e.getAction().equals("TRANSFERRED") ? "Handed over" : e.getAction().equals("ISSUED") ? "Reason" : "Remark", e.getNote());
        fact(facts, "Valid until", c.getExpiresOn() == null ? null : DAY.format(c.getExpiresOn()));

        Receipt.Line by = new Receipt.Line(e.getAction().equals("ISSUED") ? "Issued by" : "Recorded by", receipts.name(e.getByName()), TIME.format(e.getAt()));
        Receipt.Line got = received != null ? new Receipt.Line("Received by", receipts.name(received.getByName()), TIME.format(received.getAt())) : new Receipt.Line("Received by", " ", "");
        List<Receipt.Line> lines = switch (e.getAction()) {
            case "ISSUED"      -> List.of(by, got);
            case "TRANSFERRED" -> List.of(new Receipt.Line("Handed over by", " ", ""), got, by);
            case "RETURNED"    -> List.of(new Receipt.Line("Returned by", " ", ""), new Receipt.Line("Taken back by", " ", ""), by);
            case "DESTROYED"   -> List.of(new Receipt.Line("Destroyed by", " ", ""), new Receipt.Line("Witness", " ", ""), by);
            default            -> List.of(by);
        };
        byte[] paper = receipts.draw(RECEIPTS.get(e.getAction()), c.getCopyNumber(), facts, null, lines, "Names with a time were signed in electronically. Empty lines are signed on paper: name, signature and date.");
        audit(doc.getId(), RECEIPTS.get(e.getAction()) + " printed: " + c.getCopyNumber());
        return new Issued(paper, c.getCopyNumber().replace('/', '_') + "_" + e.getAction().toLowerCase(Locale.ROOT) + ".pdf");
    }

    private static final Map<String, String> RECEIPTS = Map.of("ISSUED", "Copy issue receipt", "TRANSFERRED", "Copy handover record", "RETURNED", "Copy return receipt",
            "DESTROYED", "Copy destruction record", "LOST", "Lost copy record", "VOID", "Void copy record");
    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final java.time.format.DateTimeFormatter TIME = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH);

    private static void fact(List<String[]> to, String label, String value) {
        if (value != null && !value.isBlank()) to.add(new String[]{label, value});
    }

    public CopyDtos.Counts counts() {
        requireRegister();
        List<DocumentCopy> recalled = copies.findByStatus(CopyStatus.RECALLED);
        return new CopyDtos.Counts(copies.findByStatus(CopyStatus.ISSUED).size() + (long) recalled.size(), recalled.size(),
                recalled.stream().filter(c -> c.overdue(today())).count(),
                requests.findByStatusOrderByRequestedAtAsc(CopyRequest.Status.OPEN).size());
    }

    private void requireRegister() { permissions.require(DmsAction.ISSUE_COPY, DmsAction.VIEW_ALL); }

    // ── Requests ─────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public CopyDtos.Request ask(Long documentId, CopyDtos.Ask req) {
        Document doc = readable(documentId);
        if (!doc.isEffective() || !DocumentFiles.isPdf(doc)) throw AppException.badRequest("Copies are only issued of effective PDF documents.");
        if (requests.existsByDocumentIdAndRequestedByIdAndStatus(documentId, myId(), CopyRequest.Status.OPEN)) {
            throw AppException.badRequest("You already asked for a copy of this document. It is waiting for an answer.");
        }
        CopyRequest r = requests.save(CopyRequest.builder().documentId(documentId).quantity(req.quantity())
                .department(blankToNull(req.department())).location(blankToNull(req.location())).reason(req.reason().trim())
                .status(CopyRequest.Status.OPEN).requestedById(myId()).requestedByName(myName()).requestedAt(ZoneIds.nowApp()).build());
        events.publishEvent(DocumentEvent.of(DocumentEvent.Kind.COPY_REQUESTED, documentId, myId(),
                r.getRequestedByName() + " asks for " + r.getQuantity() + ". " + r.getReason()));
        audit(documentId, "Controlled copy requested (" + r.getQuantity() + "). Reason: " + r.getReason());
        return response(r);
    }

    /** Open ones of everybody for people who issue copies, otherwise one's own. */
    public List<CopyDtos.Request> requests(boolean own) {
        if (own) return requests.findByRequestedByIdOrderByRequestedAtDesc(myId()).stream().map(this::response).toList();
        requireRegister();
        return requests.findByStatusOrderByRequestedAtAsc(CopyRequest.Status.OPEN).stream().map(this::response).toList();
    }

    @Audited(action = AuditAction.REJECT, module = AuditModule.DOCUMENT, entityType = "Document", captureNewValue = false)
    @Transactional
    public CopyDtos.Request decline(Long requestId, String reason) {
        permissions.require(DmsAction.ISSUE_COPY);
        CopyRequest r = openRequest(requestId);
        decide(r, CopyRequest.Status.DECLINED, reason);
        events.publishEvent(new DocumentEvent(DocumentEvent.Kind.COPY_DECLINED, r.getDocumentId(), myId(), reason, Set.of(r.getRequestedById())));
        audit(r.getDocumentId(), "Copy request of " + r.getRequestedByName() + " declined. Reason: " + reason);
        return response(r);
    }

    private CopyRequest openRequest(Long id) {
        CopyRequest r = requests.findById(id).orElseThrow(() -> AppException.notFound("Copy request", id));
        if (r.getStatus() != CopyRequest.Status.OPEN) throw AppException.badRequest("This request was already answered.");
        return r;
    }

    private void decide(CopyRequest r, CopyRequest.Status status, String note) {
        r.setStatus(status);
        r.setDecidedByName(myName());
        r.setDecidedAt(ZoneIds.nowApp());
        r.setDecisionNote(note);
        requests.save(r);
    }

    // ── Scanned code ─────────────────────────────────────────

    public CopyDtos.Check checkCopy(String code) {
        DocumentCopy c = copies.findByCheckCode(code).orElseThrow(() -> AppException.notFound("This code belongs to no copy issued here."));
        Document doc = documents.findById(c.getDocumentId()).orElseThrow(() -> AppException.notFound("Document", c.getDocumentId()));
        return check(doc, c);
    }

    public CopyDtos.Check checkDocument(String docNumber, String version) {
        return check(documents.findByDocNumberAndVersionAndIsDeletedFalse(docNumber, version)
                .orElseThrow(() -> AppException.notFound("No such document version: " + docNumber + " v" + version)), null);
    }

    private CopyDtos.Check check(Document doc, DocumentCopy c) {
        Document now = doc.isEffective() ? doc : documents.findCurrentEffectiveByDocNumber(doc.getDocNumber()).orElse(null);
        String result = c != null && !c.getStatus().open() ? "COPY_CLOSED"
                : doc.isEffective() ? (c != null && c.getStatus() == CopyStatus.RECALLED ? "COPY_RECALLED" : "CURRENT")
                : doc.isTerminal() ? "OLD" : "NOT_EFFECTIVE";
        return new CopyDtos.Check(result, doc.getDocNumber(), doc.getVersion(), access.canSeeTitle(doc) ? doc.getTitle() : null, doc.getStatus(),
                now == null ? null : now.getVersion(), now != null && access.canRead(now) ? now.getId() : null, doc.getEffectiveDate(),
                c == null ? null : c.getCopyNumber(), c == null ? null : c.getType().label(), c == null ? null : c.getStatus().label(),
                c == null ? null : c.place(), c == null ? null : c.getExpiresOn());
    }

    // ── Settings ─────────────────────────────────────────────

    public DmsSettings.Rules settings() {
        permissions.require(DmsAction.SETTINGS);
        return settings.current().rules();
    }

    @Audited(action = AuditAction.CONFIG_CHANGED, module = AuditModule.DOCUMENT, entityType = "DmsSettings", description = "Document settings changed")
    @Transactional
    public DmsSettings.Rules saveSettings(DmsSettings.Rules v) {
        permissions.require(DmsAction.SETTINGS);
        DmsSettings s = settings.current();
        String before = s.rules().toString();
        s.setNoDownloadCategories(join(v.noDownloadCategories()));
        s.setNoDownloadLevels(join(v.noDownloadLevels()));
        s.setCopyReturnDays(v.copyReturnDays());
        s.touch();
        settings.save(s);
        AuditContextHolder.set(AuditContext.builder().entityId(1L).description("Document settings changed from " + before + " to " + s.rules()).build());
        return s.rules();
    }

    private static String join(Set<?> values) {
        return values == null ? "" : values.stream().map(Object::toString).sorted().collect(Collectors.joining(","));
    }

    // ── Helpers ──────────────────────────────────────────────

    private Document readable(Long id) {
        return access.requireReadable(documents.findByIdAndIsDeletedFalse(id).orElseThrow(() -> AppException.notFound("Document", id)));
    }

    private DocumentCopy find(Long id) { return copies.findById(id).orElseThrow(() -> AppException.notFound("Copy", id)); }

    private DocumentCopy managed(Long id) {
        permissions.require(DmsAction.ISSUE_COPY);
        return find(id);
    }

    private static AppException closed(DocumentCopy c) {
        return AppException.badRequest("Copy " + c.getCopyNumber() + " is already closed: " + c.getStatus().label().toLowerCase(Locale.ROOT) + ".");
    }

    private void setKeeper(DocumentCopy c, CopyDtos.Keeper k) {
        User user = k.custodianId() == null ? null : people.findActive(k.custodianId())
                .orElseThrow(() -> AppException.badRequest("Choose an active user as keeper."));
        c.setCustodianId(user == null ? null : user.getId());
        c.setCustodianName(user == null ? blankToNull(k.custodianName()) : DmsPeople.nameOf(user));
        c.setDepartment(blankToNull(k.department()));
        c.setLocation(blankToNull(k.location()));
        if (c.place().isBlank()) throw AppException.badRequest("Say who gets the copy or where it goes.");
    }

    private boolean isKeeper(DocumentCopy c) { return c.getCustodianId() != null && c.getCustodianId().equals(myId()); }

    /** @param doc null when not needed: "replace" is then left out */
    private Set<String> actions(DocumentCopy c, Document doc) {
        Set<String> can = new LinkedHashSet<>();
        if (!c.getStatus().open()) return can;
        boolean inUse = c.getStatus() == CopyStatus.ISSUED, manage = permissions.has(DmsAction.ISSUE_COPY);
        if (isKeeper(c) && inUse && c.getMedium() == DocumentCopy.Medium.ELECTRONIC) can.add("open");
        if (isKeeper(c) && inUse && c.getReceivedAt() == null) can.add("receive");
        if (manage && inUse) can.addAll(List.of("transfer", "recall"));
        if (manage && doc != null && doc.isEffective() && (c.getType() != DocumentCopyType.CERTIFIED || permissions.has(DmsAction.CERTIFY))) can.add("replace");
        if (can.contains("replace") && inUse && c.getMedium() == DocumentCopy.Medium.PRINTED && !past(c)) can.add("reprint");
        if (manage || (isKeeper(c) && !inUse)) can.add("close");
        return can;
    }

    private CopyDtos.Copy response(DocumentCopy c) {
        Document doc = documents.findById(c.getDocumentId()).orElse(null);
        String title = doc == null ? null : isKeeper(c) || access.canSeeTitle(doc) ? doc.getTitle() : "Protected document";
        return new CopyDtos.Copy(c.getId(), c.getCopyNumber(), c.getType(), c.getMedium(), c.getStatus(),
                c.getDocumentId(), c.getDocNumber(), c.getVersion(), title,
                c.getCustodianId(), c.getCustodianName(), c.getDepartment(), c.getLocation(), c.getReason(), c.getExpiresOn(),
                c.getIssuedByName(), c.getIssuedAt(), c.getReceivedAt(), c.getRecalledAt(), c.getRecallReason(), c.getReturnBy(), c.overdue(today()),
                c.getClosedAt(), c.getClosedByName(), c.getClosingNote(),
                c.getReplacesId() == null ? null : copies.findById(c.getReplacesId()).map(DocumentCopy::getCopyNumber).orElse(null),
                c.getStatus().open() ? null : copies.findFirstByReplacesId(c.getId()).map(DocumentCopy::getCopyNumber).orElse(null),
                c.getStatement(), c.getPrintCount(), actions(c, doc));
    }

    private CopyDtos.Request response(CopyRequest r) {
        Document d = documents.findById(r.getDocumentId()).orElseThrow(() -> AppException.notFound("Document", r.getDocumentId()));
        return new CopyDtos.Request(r.getId(), d.getId(), d.getDocNumber(), d.getVersion(),
                access.canSeeTitle(d) || r.getRequestedById().equals(myId()) ? d.getTitle() : "Protected document", d.getStatus(),
                r.getQuantity(), r.getDepartment(), r.getLocation(), r.getReason(), r.getStatus(), r.getRequestedById(), r.getRequestedByName(),
                r.getRequestedAt(), r.getDecidedByName(), r.getDecidedAt(), r.getDecisionNote());
    }

    private void record(DocumentCopy c, String action, String note) {
        history.save(CopyEvent.builder().copyId(c.getId()).action(action).note(note).place(blankToNull(c.place())).byId(myId()).byName(myName()).at(ZoneIds.nowApp()).build());
    }

    /** Tells the keeper, or the person who issued the copy when its keeper is only a name. */
    void tellKeeper(DocumentEvent.Kind kind, List<DocumentCopy> same, String note) {
        DocumentCopy first = same.get(0);
        Long to = first.getCustodianId() != null ? first.getCustodianId() : kind == DocumentEvent.Kind.COPY_ISSUED ? null : first.getIssuedById();
        if (to != null) events.publishEvent(new DocumentEvent(kind, first.getDocumentId(), myId(), note, Set.of(to)));
    }

    private void logDownload(Document doc) {
        downloads.save(DocumentDownloadLog.builder().documentId(doc.getId()).docNumber(doc.getDocNumber()).version(doc.getVersion())
                .userId(myId()).username(myName()).kind(DocumentDownloadLog.Kind.COPY).acknowledged(true).build());   // a copy is not a reading
    }

    private static void audit(Long documentId, String text) {
        AuditContextHolder.set(AuditContext.builder().entityId(documentId).description(text).build());
    }

    private static String numbers(List<DocumentCopy> list) {
        return list.get(0).getCopyNumber() + list.stream().skip(1)
                .map(c -> ", " + c.getCopyNumber().substring(c.getCopyNumber().lastIndexOf('/') + 1)).collect(Collectors.joining());
    }

    private static LocalDate today() { return LocalDate.now(ZoneIds.app()); }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static Authentication auth() { return SecurityContextHolder.getContext().getAuthentication(); }

    private static Long myId() { return auth() != null && auth().getPrincipal() instanceof UserPrincipal p ? p.getId() : null; }

    private static String myName() { return auth() != null ? auth().getName() : "SYSTEM"; }
}
