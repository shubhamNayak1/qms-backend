package com.qms.module.dms.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsAction;
import com.qms.module.dms.dto.response.DocNumberRuleResponse;
import com.qms.module.dms.entity.DocNumberConfig;
import com.qms.module.dms.repository.DocNumberConfigRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.type.DocumentTypeRepository;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.repository.SiteRepository;
import com.qms.security.SecurityUtils;
import com.qms.module.dms.access.Me;
import com.qms.module.dms.entity.DocumentNumber;
import com.qms.module.dms.repository.DocumentNumberRepository;
import com.qms.module.dms.type.DocumentType;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

/**
 * Document numbers: prefix, optional date, running number. A type without its
 * own rule uses DOC-&lt;first three letters&gt;-yyyyMM-0001.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentNumberService {

    private static final Set<String> DATE_PATTERNS = Set.of("", "yy", "yyyy", "yyMM", "yyyyMM");
    // The number is part of web addresses and file names.
    private static final String PREFIX = "[A-Za-z0-9][A-Za-z0-9_.-]{0,19}";
    private static final Set<String> SEPARATORS = Set.of("-", "_", ".");

    private final DocNumberConfigRepository configs;
    private final DocumentRepository        documents;
    private final DmsAccess                 access;
    private final DocumentTypeRepository    types;
    private final DepartmentRepository      departments;
    private final SiteRepository            sites;
    private final DocumentNumberRepository  reserved;

    /** Two uploads at once get two numbers: the second waits for the first. */
    public String next(String category, String department) {
        DocNumberConfig rule = ruleFor(category);
        documents.waitFor("number:" + rule.getPrefix());
        return next(rule, department);
    }

    public List<DocNumberRuleResponse> rules() {
        access.require(DmsAction.NUMBERING);
        return types.findAllByOrderByNameAsc().stream().map(t -> ruleFor(t.getCode())).map(this::toResponse).toList();
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocNumberConfig",
             description = "Document numbering changed")
    @Transactional
    public DocNumberRuleResponse save(String category, String prefix, String datePattern,
                                      Integer sequenceWidth, String separator, Boolean withDepartment, Boolean withSite) {
        access.require(DmsAction.NUMBERING);
        if (!types.existsById(category)) throw AppException.badRequest("Choose one of the document types.");
        String p = prefix == null ? "" : prefix.trim();
        if (!p.matches(PREFIX)) {
            throw AppException.badRequest("The prefix can have up to 20 letters, digits, dots, dashes and underscores, and starts with a letter or digit.");
        }
        DocNumberConfig row = configs.findByCategory(category)
                .orElseGet(() -> DocNumberConfig.builder().category(category).build());
        row.setPrefix(p);
        if (datePattern != null) {
            if (!DATE_PATTERNS.contains(datePattern)) throw AppException.badRequest("Choose one of the offered date formats.");
            row.setDatePattern(datePattern);
        }
        if (separator != null) {
            if (!SEPARATORS.contains(separator)) throw AppException.badRequest("The separator can be a dash, an underscore or a dot.");
            row.setSeparator(separator);
        }
        if (sequenceWidth != null) {
            if (sequenceWidth < 2 || sequenceWidth > 8) throw AppException.badRequest("The running number can have 2 to 8 digits.");
            row.setSequenceWidth(sequenceWidth);
        }
        if (withDepartment != null) row.setWithDepartment(withDepartment);
        if (withSite != null) row.setWithSite(withSite);
        row.setUpdatedBy(SecurityUtils.getCurrentUsername().orElse("SYSTEM"));
        return toResponse(configs.save(row));
    }

    // ── Reserved numbers ─────────────────────────────────────

    public List<DocumentNumber> register() {
        access.require(DmsAction.UPLOAD, DmsAction.UPDATE, DmsAction.NUMBERING, DmsAction.VIEW_ALL);
        return reserved.findAllByOrderByReservedAtDesc();
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.DOCUMENT, entityType = "DocumentNumber", description = "Document number reserved")
    @Transactional
    public DocumentNumber reserve(String category, String department, String purpose) {
        access.require(DmsAction.UPLOAD);
        if (types.findById(category).filter(DocumentType::getActive).isEmpty()) throw AppException.badRequest("Choose one of the document types.");
        return reserved.saveAndFlush(DocumentNumber.builder().number(next(category, department)).category(category).status(DocumentNumber.Status.RESERVED)
                .purpose(purpose.trim()).reservedById(Me.id()).reservedByName(Me.name()).reservedAt(ZoneIds.nowApp()).build());
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "DocumentNumber", description = "Document number cancelled")
    @Transactional
    public DocumentNumber cancel(String number, String reason) {
        DocumentNumber n = mine(number);
        n.setCancelReason(reason.trim());
        return close(n, DocumentNumber.Status.CANCELLED);
    }

    /** Hands the reserved number to the document that is being uploaded. */
    @Transactional
    public String take(String number, String category) {
        DocumentNumber n = mine(number);
        if (!n.getCategory().equals(category)) throw AppException.badRequest(number + " was reserved for another document type.");
        return close(n, DocumentNumber.Status.USED).getNumber();
    }

    /** Takes over a number a document already had elsewhere. */
    public String adopt(String number) {
        access.require(DmsAction.NUMBERING);
        documents.waitFor("number:" + number.trim());
        return free(number);
    }

    /** The number, when no document has it and nobody reserved it. */
    public String free(String number) {
        String n = number.trim();
        if (!n.matches("[A-Za-z0-9][A-Za-z0-9._-]{1,39}")) throw AppException.badRequest("The number \"" + n + "\" can only have letters, digits, dots, dashes and underscores, up to 40.");
        if (documents.existsByDocNumberAndIsDeletedFalse(n) || reserved.existsById(n)) throw AppException.badRequest("The number " + n + " is already taken.");
        return n;
    }

    private DocumentNumber mine(String number) {
        DocumentNumber n = reserved.findById(number).orElseThrow(() -> AppException.notFound("Reserved number not found: " + number));
        if (n.getStatus() != DocumentNumber.Status.RESERVED) throw AppException.badRequest(number + " is no longer reserved.");
        if (!n.getReservedById().equals(Me.id()) && !access.has(DmsAction.UPDATE)) throw DmsAccess.missing(DmsAction.UPDATE);
        return n;
    }

    private DocumentNumber close(DocumentNumber n, DocumentNumber.Status status) {
        n.setStatus(status);
        n.setClosedAt(ZoneIds.nowApp());
        n.setClosedByName(Me.name());
        return reserved.save(n);
    }

    private DocNumberConfig ruleFor(String category) {
        return configs.findByCategory(category).orElseGet(() -> DocNumberConfig.builder()
                .category(category)
                .prefix("DOC-" + category.substring(0, Math.min(3, category.length())))
                .build());
    }

    /** A code as part of a number: only characters that work in web addresses and file names. */
    private static String part(String code) {
        String clean = code == null ? "" : code.replaceAll("[^A-Za-z0-9]", "");
        return clean.length() > 8 ? clean.substring(0, 8) : clean;
    }

    private String departmentCode(String department) {
        return departments.findAllByIsDeletedFalseOrderByNameAsc().stream()
                .filter(d -> department != null && (d.getName().equalsIgnoreCase(department.trim()) || d.getCode().equalsIgnoreCase(department.trim())))
                .map(d -> part(d.getCode())).filter(c -> !c.isEmpty()).findFirst()
                .orElseThrow(() -> AppException.badRequest("The number of this type contains the department. Choose one of the departments."));
    }

    private String next(DocNumberConfig rule, String department) {
        String sep = rule.getSeparator() == null ? "-" : rule.getSeparator();
        String date = "";
        if (rule.getDatePattern() != null && !rule.getDatePattern().isBlank()) {
            try {
                date = DateTimeFormatter.ofPattern(rule.getDatePattern()).format(LocalDate.now(ZoneIds.app()));
            } catch (RuntimeException e) {   // a pattern saved before it was checked
                date = DateTimeFormatter.ofPattern("yyyyMM").format(LocalDate.now(ZoneIds.app()));
            }
        }
        String start = rule.getPrefix() + sep
                + (Boolean.TRUE.equals(rule.getWithSite()) ? sites.findFirstByIsDeletedFalseOrderByIdAsc().map(s -> part(s.getCode())).filter(c -> !c.isEmpty()).map(c -> c + sep).orElse("") : "")
                + (Boolean.TRUE.equals(rule.getWithDepartment()) ? departmentCode(department) + sep : "")
                + (date.isEmpty() ? "" : date + sep);
        // Count on from the highest number in use.
        long last = Stream.concat(documents.findDocNumbersStartingWith(start).stream(), reserved.findNumbersStartingWith(start).stream())
                .filter(n -> n.startsWith(start)).map(n -> n.substring(start.length()))
                .filter(n -> n.matches("\\d{1,9}")).mapToLong(Long::parseLong).max().orElse(0);
        int width = rule.getSequenceWidth() == null ? 4 : Math.max(2, rule.getSequenceWidth());
        return start + String.format("%0" + width + "d", last + 1);
    }

    private DocNumberRuleResponse toResponse(DocNumberConfig r) {
        // With a department in the number, the first one serves as the example.
        String example = departments.findAllByIsDeletedFalseOrderByNameAsc().stream().map(d -> d.getName()).findFirst().orElse(null);
        String next = Boolean.TRUE.equals(r.getWithDepartment()) && example == null ? null : next(r, example);
        return new DocNumberRuleResponse(r.getCategory(), r.getPrefix(), r.getDatePattern(),
                r.getSequenceWidth(), r.getSeparator(), Boolean.TRUE.equals(r.getWithDepartment()), Boolean.TRUE.equals(r.getWithSite()), r.getId() != null, next, r.getUpdatedBy(), r.getUpdatedAt());
    }
}
