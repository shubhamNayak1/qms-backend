package com.qms.module.dms.type;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsAction;
import com.qms.security.SecurityUtils;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentTypeService {

    private final DocumentTypeRepository types;
    private final DmsAccess access;
    private final com.qms.module.dms.repository.DocumentRepository documents;

    /** What the admin screen reads and writes. The code is only read when a type is added. */
    public record View(String code,
                       @NotBlank(message = "Enter a name") @Size(max = 100, message = "The name can have up to 100 characters") String name,
                       @NotNull Boolean active, @NotNull Set<String> requiredFields, @NotNull Boolean reviewStep,
                       @NotNull @Min(value = 1, message = "Allow at least 1 day") @Max(value = 90, message = "Allow at most 90 days") Integer reviewDays,
                       @NotNull @Min(value = 1, message = "Allow at least 1 day") @Max(value = 90, message = "Allow at most 90 days") Integer approvalDays,
                       @Min(value = 1, message = "The review interval is at least 1 month")
                       @Max(value = 120, message = "The review interval is at most 120 months") Integer reviewMonths,
                       Boolean external, Boolean changeRequest,
                       @Min(value = 1, message = "Keep documents for at least 1 year") @Max(value = 100, message = "Enter at most 100 years") Integer retentionYears, VersionScheme versionScheme,
                       Boolean approvalPage, Boolean pageDesign, @Size(max = 4000, message = "The headings can have up to 4000 characters") String outline,
                       @Min(value = 1, message = "At least 1 person must approve") @Max(value = 10, message = "At most 10 people can be needed") Integer approversNeeded, Boolean inOrder) {}

    public List<View> all() { return types.findAllByOrderByNameAsc().stream().map(DocumentTypeService::view).toList(); }

    public DocumentType of(String code) {
        return types.findById(code).orElseGet(() -> DocumentType.builder().code(code).name(code).build());
    }

    /** The type of a new document. */
    public DocumentType forNew(String code) {
        return types.findById(code == null ? "" : code).filter(DocumentType::getActive)
                .orElseThrow(() -> AppException.badRequest("Choose one of the document types."));
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.DOCUMENT, entityType = "DocumentType", description = "Document type added")
    @Transactional
    public View add(View v) {
        access.require(DmsAction.SETTINGS);
        String code = v.code() == null ? "" : v.code().trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_]{1,29}")) {
            throw AppException.badRequest("The code has 2 to 30 letters, digits and underscores, and starts with a letter.");
        }
        if (types.existsById(code)) throw AppException.badRequest("There is already a type with the code " + code + ".");
        return save(DocumentType.builder().code(code).build(), v);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentType", description = "Document type changed")
    @Transactional
    public View change(String code, View v) {
        access.require(DmsAction.SETTINGS);
        return save(types.findById(code).orElseThrow(() -> AppException.notFound("Document type", code)), v);
    }

    private View save(DocumentType t, View v) {
        String name = v.name().trim();
        if (types.findAllByOrderByNameAsc().stream().anyMatch(x -> x.getName().equalsIgnoreCase(name) && !x.getCode().equals(t.getCode()))) {
            throw AppException.badRequest("Another type already has this name.");
        }
        if (!DocumentType.FIELDS.keySet().containsAll(v.requiredFields())) throw AppException.badRequest("Choose from the offered details.");
        t.setName(name);
        t.setActive(v.active());
        t.setRequiredFields(String.join(",", DocumentType.FIELDS.keySet().stream().filter(v.requiredFields()::contains).toList()));
        t.setReviewStep(v.reviewStep());
        t.setReviewDays(v.reviewDays());
        t.setApprovalDays(v.approvalDays());
        t.setReviewMonths(v.reviewMonths());
        if (v.approversNeeded() != null) t.setApproversNeeded(v.approversNeeded());
        if (v.inOrder() != null) t.setInOrder(v.inOrder());
        if (v.external() != null) t.setExternal(v.external());
        if (v.changeRequest() != null) t.setChangeRequest(v.changeRequest());
        if (v.versionScheme() != null) t.setVersionScheme(v.versionScheme());
        if (v.approvalPage() != null) t.setApprovalPage(v.approvalPage());
        if (v.pageDesign() != null) t.setPageDesign(v.pageDesign());
        if (v.outline() != null) {
            List<String> headings = v.outline().lines().map(String::trim).filter(l -> !l.isEmpty()).toList();
            if (headings.size() > 60 || headings.stream().anyMatch(h -> h.length() > 200)) throw AppException.badRequest("Use up to 60 headings with up to 200 characters each.");
            t.setOutline(headings.isEmpty() ? null : String.join("\n", headings));
        }
        boolean keepsLonger = !java.util.Objects.equals(t.getRetentionYears(), v.retentionYears());
        t.setRetentionYears(v.retentionYears());
        if (keepsLonger) documents.keepFor(t.getCode(), v.retentionYears());
        t.setUpdatedAt(ZoneIds.nowApp());
        t.setUpdatedBy(SecurityUtils.getCurrentUsername().orElse("SYSTEM"));
        return view(types.save(t));
    }

    private static View view(DocumentType t) {
        return new View(t.getCode(), t.getName(), t.getActive(), new java.util.LinkedHashSet<>(t.required()), t.getReviewStep(),
                t.getReviewDays(), t.getApprovalDays(), t.getReviewMonths(), t.getExternal(), t.getChangeRequest(), t.getRetentionYears(), t.scheme(),
                t.getApprovalPage(), t.getPageDesign(), t.getOutline(), t.getApproversNeeded(), t.getInOrder());
    }
}
