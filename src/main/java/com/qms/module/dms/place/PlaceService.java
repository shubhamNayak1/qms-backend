package com.qms.module.dms.place;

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
import com.qms.module.dms.service.DmsCopyWatermarkService;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.dms.service.DocumentFiles;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/** Places where documents are used, each with a QR code that leads to the current versions. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlaceService {

    private final PlaceRepository         places;
    private final PlaceDocumentRepository links;
    private final DocumentRepository      documents;
    private final DocumentAccessService   access;
    private final DmsAccess               permissions;
    private final DocumentFiles           files;
    private final DmsCopyWatermarkService stamps;

    public record Save(@NotBlank(message = "Enter a name") @Size(max = 150, message = "The name can have up to 150 characters") String name,
                       @NotNull(message = "Choose what it is") Place.Kind kind, @Size(max = 150) String department, @NotNull Boolean active,
                       @NotNull Set<String> docNumbers) {}
    /** @param id the version to open; null when there is none or this person may not open it
     *  @param state CURRENT, PROTECTED (there is one, but not for this person) or NONE (nothing in use) */
    public record DocView(String docNumber, Long id, String title, String version, String category, java.time.LocalDate effectiveDate, String state) {}
    public record View(Long id, String name, Place.Kind kind, String department, boolean active, List<DocView> documents) {}

    public List<View> all() {
        requireSeen();
        Map<Long, List<String>> byPlace = links.findByEndedAtIsNullOrderByDocNumberAsc().stream()
                .collect(Collectors.groupingBy(PlaceDocument::getPlaceId, Collectors.mapping(PlaceDocument::getDocNumber, Collectors.toList())));
        Map<String, DocView> current = current(byPlace.values().stream().flatMap(List::stream).collect(Collectors.toSet()));
        return places.findAllByOrderByNameAsc().stream().map(p -> view(p, byPlace.getOrDefault(p.getId(), List.of()), current)).toList();
    }

    /** The page behind the QR code. */
    public View byCode(String code) {
        return view(places.findByCode(code).filter(Place::getActive).orElseThrow(() -> AppException.notFound("This code belongs to no place in use.")));
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.DOCUMENT, entityType = "DocumentPlace")
    @Transactional
    public View add(Save s) {
        return save(Place.builder().code(UUID.randomUUID().toString().replace("-", "")).createdByName(Me.name()).createdAt(ZoneIds.nowApp()).build(), s);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentPlace", entityIdArgIndex = 0)
    @Transactional
    public View change(Long id, Save s) { return save(find(id), s); }

    private View save(Place p, Save s) {
        permissions.require(DmsAction.ISSUE_COPY);
        String name = s.name().trim();
        places.findByNameIgnoreCase(name).filter(x -> !x.getId().equals(p.getId())).ifPresent(x -> { throw AppException.badRequest("There is already a place with this name."); });
        p.setName(name);
        p.setKind(s.kind());
        p.setDepartment(s.department() == null || s.department().isBlank() ? null : s.department().trim());
        p.setActive(s.active());
        places.saveAndFlush(p);

        List<PlaceDocument> now = links.findByPlaceIdAndEndedAtIsNullOrderByDocNumberAsc(p.getId());
        Set<String> before = now.stream().map(PlaceDocument::getDocNumber).collect(Collectors.toCollection(TreeSet::new));
        Set<String> added = new TreeSet<>(s.docNumbers()), removed = new TreeSet<>(before);
        added.removeAll(before);
        removed.removeAll(s.docNumbers());
        Map<String, DocView> known = current(added);
        for (String n : added) {
            if (known.get(n).id() == null) throw AppException.badRequest(n + " is no effective document you can open.");
            links.save(PlaceDocument.builder().placeId(p.getId()).docNumber(n).addedByName(Me.name()).addedAt(ZoneIds.nowApp()).build());
        }
        now.stream().filter(l -> removed.contains(l.getDocNumber())).forEach(l -> { l.setEndedAt(ZoneIds.nowApp()); l.setEndedByName(Me.name()); links.save(l); });
        links.flush();
        AuditContextHolder.set(AuditContext.builder().entityId(p.getId()).description("Place " + name + (p.getActive() ? "" : " switched off")
                + (added.isEmpty() ? "" : ". Documents added: " + String.join(", ", added)) + (removed.isEmpty() ? "" : ". Documents removed: " + String.join(", ", removed))).build());
        return view(p);
    }

    /** A page to print and put up, with the QR code. */
    public byte[] label(Long id) {
        permissions.require(DmsAction.ISSUE_COPY);
        Place p = find(id);
        return stamps.label(p.getName(), p.getDepartment(), files.site() + "/dms/place?p=" + p.getCode());
    }

    public String nameOf(Long id) { return find(id).getName(); }

    private Place find(Long id) { return places.findById(id).orElseThrow(() -> AppException.notFound("Place", id)); }

    private void requireSeen() { permissions.require(DmsAction.ISSUE_COPY, DmsAction.VIEW_ALL, DmsAction.VIEW); }

    private View view(Place p) {
        List<String> numbers = links.findByPlaceIdAndEndedAtIsNullOrderByDocNumberAsc(p.getId()).stream().map(PlaceDocument::getDocNumber).toList();
        return view(p, numbers, current(new HashSet<>(numbers)));
    }

    private static View view(Place p, List<String> numbers, Map<String, DocView> current) {
        return new View(p.getId(), p.getName(), p.getKind(), p.getDepartment(), p.getActive(), numbers.stream().map(current::get).toList());
    }

    /** What is in force now under these numbers, as far as this person may know. */
    private Map<String, DocView> current(Set<String> numbers) {
        Map<String, DocView> out = new HashMap<>();
        if (numbers.isEmpty()) return out;
        DocumentAccessService.Viewer me = access.currentViewer();
        for (Document d : documents.findByDocNumberInAndIsDeletedFalse(numbers)) {
            if (!d.isEffective()) continue;
            boolean open = DocumentAccessService.canRead(d, me);
            out.put(d.getDocNumber(), new DocView(d.getDocNumber(), open ? d.getId() : null, open ? d.getTitle() : null, d.getVersion(), d.getCategory(), d.getEffectiveDate(), open ? "CURRENT" : "PROTECTED"));
        }
        numbers.forEach(n -> out.putIfAbsent(n, new DocView(n, null, null, null, null, null, "NONE")));
        return out;
    }
}
