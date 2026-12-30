package com.qms.module.dms.written;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.*;
import com.qms.module.dms.access.*;
import com.qms.module.dms.dto.request.UploadRequest;
import com.qms.module.dms.dto.response.DocumentResponse;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.*;
import com.qms.module.dms.service.storage.StorageService;
import com.qms.module.dms.text.DocumentTextService;
import com.qms.module.dms.type.DocumentTypeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Documents written in the application. The text becomes a PDF, and from there on it is a document like an uploaded one:
 * the same number, versions, approvals, stamps and copies.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WrittenService {

    private static final int MAX = 15_000_000;

    private final DocumentService       service;
    private final DocumentRepository    documents;
    private final WrittenTextRepository texts;
    private final DocumentAccessService access;
    private final DmsAccess             permissions;
    private final DocumentTypeService   types;
    private final FileValidator         validator;
    private final StorageService        storage;
    private final DocumentFiles         files;
    private final DocumentTextService   search;

    public record New(@NotNull @Valid UploadRequest details, @NotEmpty(message = "Add at least one section") @Size(max = 60, message = "Use up to 60 sections") List<@Valid Section> sections) {}
    /** @param basedOn the revision the writer started from */
    public record Change(@NotNull Integer basedOn, @NotEmpty(message = "Add at least one section") @Size(max = 60, message = "Use up to 60 sections") List<@Valid Section> sections) {}
    /** @param documentId the draft, or null; newVersionOf is the version a new one starts from */
    public record Preview(Long documentId, Long newVersionOf, String title, String category, String department,
                          @NotEmpty(message = "Add at least one section") @Size(max = 60, message = "Use up to 60 sections") List<@Valid Section> sections) {}
    /** @param revision 0 when the document was not written here and the headings come from its type */
    public record Text(int revision, List<Section> sections, String savedByName, LocalDateTime savedAt) {}

    /** The text to go on with: the saved one, or the headings of the type. */
    public Text read(Long id) {
        Document doc = open(id);
        if (!permissions.mayWork(doc) && !permissions.has(DmsAction.UPLOAD)) throw DmsAccess.missing(DmsAction.UPLOAD, DmsAction.UPDATE);
        return texts.findFirstByDocumentIdOrderByRevisionDesc(id)
                .map(t -> new Text(t.getRevision(), Section.read(t.getSections()), t.getSavedByName(), t.getSavedAt()))
                .orElseGet(() -> new Text(0, types.of(doc.getCategory()).headings().stream().map(h -> new Section(h, "")).toList(), null, null));
    }

    @Transactional
    public DocumentResponse create(New w) {
        permissions.require(DmsAction.UPLOAD);
        List<Section> sections = clean(w.sections());
        return keep(service.upload(file(w.details().getTitle(), sections), null, w.details()).getId(), sections);
    }

    @Transactional
    public DocumentResponse newVersion(Long parentId, New w) {
        permissions.require(DmsAction.UPLOAD);
        open(parentId);
        List<Section> sections = clean(w.sections());
        if (!w.details().isAllowDuplicate()) {
            texts.findFirstByDocumentIdOrderByRevisionDesc(parentId).filter(t -> Section.read(t.getSections()).equals(sections)).ifPresent(t -> {
                throw AppException.conflict("The text is the same as in the version before.");
            });
        }
        return keep(service.uploadNewVersion(parentId, file(w.details().getTitle(), sections), null, w.details()).getId(), sections);
    }

    private DocumentResponse keep(Long id, List<Section> sections) {
        documents.findById(id).orElseThrow().setWritten(true);
        store(id, 1, sections);
        search.take(id);
        return service.getById(id);
    }

    private void store(Long id, int revision, List<Section> sections) {
        texts.save(WrittenText.builder().documentId(id).revision(revision).sections(Section.write(sections)).savedByName(Me.name()).savedAt(LocalDateTime.now()).build());
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, description = "Text changed")
    @Transactional
    public DocumentResponse change(Long id, Change c) {
        documents.waitFor("text:" + id);
        Document doc = open(id);
        if (!permissions.mayWork(doc)) throw DmsAccess.missing(DmsAction.UPDATE);
        if (!Boolean.TRUE.equals(doc.getWritten())) throw AppException.badRequest("This version was uploaded as a file, so its text can't be changed here.");
        if (doc.getStatus() != DocumentStatus.DRAFT) throw AppException.badRequest("Only the text of a draft can be changed. Start a new version instead.");
        WrittenText last = texts.findFirstByDocumentIdOrderByRevisionDesc(id).orElseThrow(() -> AppException.notFound("Text of document", id));
        if (!last.getRevision().equals(c.basedOn())) {
            throw AppException.conflict(last.getSavedByName() + " saved this text while you were writing. Copy what you changed, close this window and open the text again.");
        }
        List<Section> before = Section.read(last.getSections()), after = clean(c.sections());
        if (before.equals(after)) return service.getById(id);

        MultipartFile file = file(doc.getTitle(), after);
        String mimeType = validator.validateAndDetectMimeType(file), checksum = validator.computeChecksum(file);
        doc.setStorageKey(storage.store(file, doc.getDocNumber(), doc.getVersion()));   // the file before stays in the storage
        doc.setMimeType(mimeType);
        doc.setSha256Checksum(checksum);
        doc.setFileSizeBytes(file.getSize());
        doc.setOriginalFilename(file.getOriginalFilename());
        documents.save(doc);
        store(id, last.getRevision() + 1, after);
        search.take(id);
        AuditContextHolder.set(AuditContext.builder().description(changes(before, after) + ". Saved text no. " + (last.getRevision() + 1)).build());
        return service.getById(id);
    }

    static String changes(List<Section> before, List<Section> after) {
        List<String> old = before.stream().map(Section::title).toList(), now = after.stream().map(Section::title).toList();
        List<String> parts = new ArrayList<>();
        add(parts, "Text changed in", after.stream().filter(s -> old.contains(s.title()) && !before.contains(s)).map(Section::title).toList());
        add(parts, "sections added", now.stream().filter(t -> !old.contains(t)).toList());
        add(parts, "sections taken out", old.stream().filter(t -> !now.contains(t)).toList());
        String all = parts.isEmpty() ? "Order of the sections changed" : String.join("; ", parts);
        return all.length() > 800 ? all.substring(0, 800) + "…" : all;
    }

    private static void add(List<String> parts, String what, List<String> titles) { if (!titles.isEmpty()) parts.add(what + ": " + String.join(", ", titles)); }

    /** How the document will look; nothing is saved. */
    public byte[] preview(Preview p) {
        Document from = p.documentId() != null ? open(p.documentId()) : p.newVersionOf() != null ? open(p.newVersionOf()) : null;
        if (!permissions.has(DmsAction.UPLOAD) && (from == null || !permissions.mayWork(from))) throw DmsAccess.missing(DmsAction.UPLOAD, DmsAction.UPDATE);
        String title = p.title() == null || p.title().isBlank() ? (from == null ? "Without title" : from.getTitle()) : p.title().trim();
        // A document of its own: the stored one must not change with it.
        Document shown = Document.builder().title(title).written(true).authorName(Me.name()).ownerName(from == null ? Me.name() : from.getOwnerName())
                .docNumber(from == null ? "Number not given yet" : from.getDocNumber()).version(p.documentId() != null ? from.getVersion() : from == null ? "1.0" : "next")
                .category(from == null ? p.category() : from.getCategory()).department(from == null ? p.department() : from.getDepartment()).build();
        return files.preview(shown, WrittenPdf.make(title, clean(p.sections())), Me.name());
    }

    private Document open(Long id) {
        return access.requireReadable(documents.findById(id).orElseThrow(() -> AppException.notFound("Document", id)));
    }

    private static List<Section> clean(List<Section> sections) {
        List<Section> out = sections.stream().map(s -> new Section(s.title().trim().replaceAll("\\s+", " "), WrittenHtml.clean(s.html()))).toList();
        if (out.stream().mapToLong(s -> s.html().length()).sum() > MAX) throw AppException.badRequest("The text with its pictures is too large. Use smaller pictures.");
        return out;
    }

    private static MultipartFile file(String title, List<Section> sections) {
        String name = title.trim().replaceAll("[^\\p{L}\\p{N}._ -]+", " ").replaceAll("\\.{2,}", ".").replaceAll("\\s+", " ").trim();
        return new PdfFile((name.isEmpty() ? "Document" : name.length() > 120 ? name.substring(0, 120).trim() : name) + ".pdf", WrittenPdf.make(title.trim(), sections));
    }
}
