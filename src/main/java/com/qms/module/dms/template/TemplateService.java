package com.qms.module.dms.template;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.dms.access.*;
import com.qms.module.dms.service.FileValidator;
import com.qms.module.dms.service.storage.StorageService;
import com.qms.module.dms.type.DocumentTypeService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TemplateService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final DocumentTemplateRepository templates;
    private final StorageService             storage;
    private final FileValidator              validator;
    private final DocumentTypeService        types;
    private final DmsAccess                  permissions;
    private final DmsPeople                  people;

    public record View(Long id, String name, String category, String fileName, boolean active, String createdByName, java.time.LocalDateTime createdAt) {}
    public record Filled(String name, String mimeType, byte[] bytes) {}

    /** The ones in use; people who look after the settings also see the others. */
    public List<View> all() {
        permissions.require(DmsAction.UPLOAD, DmsAction.UPDATE, DmsAction.SETTINGS);
        boolean settings = permissions.has(DmsAction.SETTINGS);
        return templates.findAllByOrderByNameAsc().stream().filter(t -> settings || t.getActive()).map(TemplateService::view).toList();
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.DOCUMENT, entityType = "DocumentTemplate")
    @Transactional
    public View add(MultipartFile file, String name, String category) {
        permissions.require(DmsAction.SETTINGS);
        if (name == null || name.isBlank() || name.trim().length() > 150) throw AppException.badRequest("Enter a name with up to 150 characters.");
        String type = category == null || category.isBlank() ? null : types.forNew(category).getCode();
        String mime = validator.validateAndDetectMimeType(file);
        if (!mime.contains("wordprocessingml") && !mime.contains("spreadsheetml")) throw AppException.badRequest("Use a Word (.docx) or Excel (.xlsx) file.");
        DocumentTemplate t = templates.saveAndFlush(DocumentTemplate.builder().name(name.trim()).category(type).fileName(file.getOriginalFilename()).mimeType(mime)
                .storageKey(storage.store(file, "templates", String.valueOf(System.currentTimeMillis()))).createdByName(Me.name()).createdAt(ZoneIds.nowApp()).build());
        audit(t, "Template added: " + t.getName() + " (" + t.getFileName() + ")");
        return view(t);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentTemplate", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public View use(Long id, boolean active) {
        permissions.require(DmsAction.SETTINGS);
        DocumentTemplate t = find(id);
        t.setActive(active);
        audit(t, "Template " + (active ? "switched on: " : "switched off: ") + t.getName());
        return view(templates.save(t));
    }

    /** The template to write in. In a Word file the marks are filled with what is known already. */
    public Filled file(Long id, String title, String number, String department) {
        permissions.require(DmsAction.UPLOAD, DmsAction.UPDATE, DmsAction.SETTINGS);
        DocumentTemplate t = find(id);
        if (!t.getActive() && !permissions.has(DmsAction.SETTINGS)) throw AppException.notFound("Template", id);
        try (InputStream in = storage.retrieve(t.getStorageKey())) {
            byte[] bytes = in.readAllBytes();
            if (t.getMimeType().contains("wordprocessingml") && title != null && !title.isBlank()) {
                Map<String, String> v = new LinkedHashMap<>();
                v.put("title", title.trim());
                v.put("number", number == null || number.isBlank() ? "" : number.trim());
                v.put("department", department == null ? "" : department.trim());
                v.put("type", t.getCategory() == null ? "" : types.of(t.getCategory()).getName());
                v.put("version", types.of(t.getCategory() == null ? "" : t.getCategory()).scheme().label(1, 0));
                v.put("author", people.findActive(Me.id()).map((User u) -> DmsPeople.nameOf(u)).orElse(Me.name()));
                v.put("date", DAY.format(ZoneIds.nowApp()));
                bytes = WordFiller.fill(bytes, v);
            }
            return new Filled(t.getFileName(), t.getMimeType(), bytes);
        } catch (IOException e) {
            throw AppException.internalError("The template could not be opened: " + e.getMessage());
        }
    }

    private DocumentTemplate find(Long id) { return templates.findById(id).orElseThrow(() -> AppException.notFound("Template", id)); }

    private static View view(DocumentTemplate t) { return new View(t.getId(), t.getName(), t.getCategory(), t.getFileName(), t.getActive(), t.getCreatedByName(), t.getCreatedAt()); }

    private static void audit(DocumentTemplate t, String text) { AuditContextHolder.set(AuditContext.builder().entityId(t.getId()).description(text).build()); }
}
