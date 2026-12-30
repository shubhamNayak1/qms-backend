package com.qms.module.dms.text;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.dms.service.DocumentFiles;
import com.qms.module.dms.type.DocumentTypeService;
import com.qms.module.dms.written.WrittenTexts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/** The text of the stored files: taken out, searched and compared. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentTextService {

    private static final int CONTEXT = 2;   // unchanged lines shown around a change

    private final DocumentTextRepository texts;
    private final DocumentRepository     documents;
    private final DocumentFiles          files;
    private final DocumentAccessService  access;
    private final DmsAccess              permissions;
    private final DocumentTypeService    types;
    private final WrittenTexts           written;

    /** @param kind SAME, ADDED, REMOVED or GAP (lines left out, their number in {@code text}) */
    public record Line(String kind, String text) {}
    public record Field(String label, String before, String after) {}
    public record Comparison(String before, String after, List<Field> fields, List<Line> lines, int added, int removed, List<String> notes) {}

    /** Takes the text out of one file. A file that can't be read is not tried again. */
    @Transactional
    public DocumentText take(Long documentId) {
        Document doc = documents.findById(documentId).orElseThrow(() -> AppException.notFound("Document", documentId));
        TextReader.Result r;
        if (!doc.hasFile()) r = new TextReader.Result("", "Version " + doc.getVersion() + " has no file.");
        else if (Boolean.TRUE.equals(doc.getWritten())) r = new TextReader.Result(written.plain(documentId), null);
        else try { r = TextReader.read(files.original(doc), doc.getMimeType()); } catch (RuntimeException ex) {
            log.warn("File of document {} could not be opened: {}", documentId, ex.getMessage());
            r = new TextReader.Result("", "The file could not be opened.");
        }
        return texts.save(new DocumentText(documentId, r.text(), r.note(), ZoneIds.nowApp()));
    }

    /** Headings without text, in a document written here. */
    public List<String> emptySections(Document doc) { return Boolean.TRUE.equals(doc.getWritten()) ? written.empty(doc.getId()) : List.of(); }

    /** Documents whose file holds words that begin like these; null when nothing was asked. */
    @Transactional(readOnly = true)
    public Set<Long> containing(String words) {
        String query = Arrays.stream(words == null ? new String[0] : words.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .filter(w -> !w.isBlank()).map(w -> w + ":*").collect(Collectors.joining(" & "));
        return query.isEmpty() ? null : new HashSet<>(texts.findContaining(query));
    }

    @Transactional
    public Comparison compare(Long id, Long otherId) {
        Document x = open(id), y = open(otherId);
        if (!x.getDocNumber().equals(y.getDocNumber()) || x.getId().equals(y.getId())) throw AppException.badRequest("Choose two versions of the same document.");
        boolean older = Comparator.comparing(Document::getMajorVersion).thenComparing(Document::getMinorVersion).compare(x, y) < 0;
        Document before = older ? x : y, after = older ? y : x;
        DocumentText a = text(before), b = text(after);
        List<LineDiff.Line> all = a.getContent().isEmpty() || b.getContent().isEmpty() ? List.of() : LineDiff.of(a.getContent().lines().toList(), b.getContent().lines().toList());
        List<String> notes = new ArrayList<>();
        for (Document d : List.of(before, after)) {
            String note = (d == before ? a : b).getNote();
            if (note != null) notes.add("Version " + d.getVersion() + ": " + note);
        }
        return new Comparison(before.getVersion(), after.getVersion(), fields(before, after), shorten(all),
                (int) all.stream().filter(l -> l.kind() == LineDiff.Kind.ADDED).count(), (int) all.stream().filter(l -> l.kind() == LineDiff.Kind.REMOVED).count(), notes);
    }

    private DocumentText text(Document d) { return texts.findById(d.getId()).orElseGet(() -> take(d.getId())); }

    private Document open(Long id) {
        Document d = access.requireReadable(documents.findById(id).orElseThrow(() -> AppException.notFound("Document", id)));
        permissions.requireHistory(d);
        return d;
    }

    private List<Field> fields(Document a, Document b) {
        List<Field> out = new ArrayList<>();
        differ(out, "Title", a.getTitle(), b.getTitle());
        differ(out, "Description", a.getDescription(), b.getDescription());
        differ(out, "Department", a.getDepartment(), b.getDepartment());
        differ(out, "Owner", a.getOwnerName(), b.getOwnerName());
        differ(out, "Site", a.getSite(), b.getSite());
        differ(out, "Process", a.getProcess(), b.getProcess());
        differ(out, "Risk level", a.getRiskLevel(), b.getRiskLevel());
        differ(out, "Edition", a.getEdition(), b.getEdition());
        differ(out, "Effective date", a.getEffectiveDate(), b.getEffectiveDate());
        differ(out, "Expiry date", a.getExpiryDate(), b.getExpiryDate());
        differ(out, "File", a.getOriginalFilename(), b.getOriginalFilename());
        return out;
    }

    private static void differ(List<Field> out, String label, Object a, Object b) {
        String x = a == null ? "" : a.toString().trim(), y = b == null ? "" : b.toString().trim();
        if (!x.equals(y)) out.add(new Field(label, x, y));
    }

    /** Leaves out long stretches where nothing changed. */
    static List<Line> shorten(List<LineDiff.Line> all) {
        boolean[] show = new boolean[all.size()];
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).kind() == LineDiff.Kind.SAME) continue;
            Arrays.fill(show, Math.max(0, i - CONTEXT), Math.min(all.size(), i + CONTEXT + 1), true);
        }
        List<Line> out = new ArrayList<>();
        for (int i = 0; i < all.size(); ) {
            if (show[i]) { out.add(new Line(all.get(i).kind().name(), all.get(i).text())); i++; continue; }
            int from = i;
            while (i < all.size() && !show[i]) i++;
            out.add(new Line("GAP", String.valueOf(i - from)));
        }
        return out;
    }
}
