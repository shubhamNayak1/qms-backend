package com.qms.module.dms.type;

import com.qms.module.dms.entity.Document;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** A kind of document (SOP, policy, …): the details it needs, its approval steps and its review interval. */
@Entity
@Table(name = "dms_types")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DocumentType {

    /** Details an admin can make mandatory, with the name people see and where to find the value. */
    public static final Map<String, Field> FIELDS = new LinkedHashMap<>();
    public record Field(String label, Function<Document, Object> value) {}
    static {
        FIELDS.put("description",       new Field("Description", Document::getDescription));
        FIELDS.put("department",        new Field("Department", Document::getDepartment));
        FIELDS.put("site",              new Field("Site", Document::getSite));
        FIELDS.put("process",           new Field("Process", Document::getProcess));
        FIELDS.put("riskLevel",         new Field("Risk level", Document::getRiskLevel));
        FIELDS.put("retentionCategory", new Field("Retention category", Document::getRetentionCategory));
        FIELDS.put("tags",              new Field("Tags", Document::getTags));
        FIELDS.put("reviewDate",        new Field("Review date", Document::getReviewDate));
        FIELDS.put("expiryDate",        new Field("Expiry date", Document::getExpiryDate));
    }

    @Id @Column(length = 30) private String code;
    @Column(nullable = false, length = 100) private String name;
    /** Switched off: no new documents of this type; existing ones stay. */
    @Column(nullable = false) @Builder.Default private Boolean active = true;
    @Column(name = "required_fields", nullable = false, length = 300) @Builder.Default private String requiredFields = "";
    /** A review (permission DMS_CHECK) comes before the approval. */
    @Column(name = "review_step", nullable = false) @Builder.Default private Boolean reviewStep = false;
    @Column(name = "review_days", nullable = false) @Builder.Default private Integer reviewDays = 5;
    @Column(name = "approval_days", nullable = false) @Builder.Default private Integer approvalDays = 5;
    /** So many people must approve. */
    @Column(name = "approvers_needed", nullable = false) @Builder.Default private Integer approversNeeded = 1;
    /** The chosen people review and approve one after another instead of at the same time. */
    @Column(name = "in_order", nullable = false) @Builder.Default private Boolean inOrder = false;
    /** Months until the periodic review, when a document has no review date of its own. */
    @Column(name = "review_months") private Integer reviewMonths;
    /** Made by others (a standard, a manual): publisher, edition and link instead of a department. */
    @Column(nullable = false) @Builder.Default private Boolean external = false;
    /** New documents and versions need an accepted change request. */
    @Column(name = "change_request", nullable = false) @Builder.Default private Boolean changeRequest = false;
    /** Years a closed document is kept at least. */
    @Column(name = "retention_years") private Integer retentionYears;
    @Enumerated(EnumType.STRING) @Column(name = "version_scheme", nullable = false, length = 10) @Builder.Default private VersionScheme versionScheme = VersionScheme.DECIMAL;
    /** A page with the approvals is put in front of its PDF documents. */
    @Column(name = "approval_page", nullable = false) @Builder.Default private Boolean approvalPage = true;
    /** Header and footer of the PDF template go on every page of uploaded PDF files, too. */
    @Column(name = "page_design", nullable = false) @Builder.Default private Boolean pageDesign = false;
    /** Headings a document written in the application starts with, one per line. */
    @Column(columnDefinition = "TEXT") private String outline;
    @Column(name = "updated_at") private LocalDateTime updatedAt;
    @Column(name = "updated_by") private String updatedBy;

    public VersionScheme scheme() { return versionScheme == null ? VersionScheme.DECIMAL : versionScheme; }

    public List<String> headings() {
        return outline == null ? List.of() : outline.lines().map(String::trim).filter(l -> !l.isEmpty()).toList();
    }

    public List<String> required() {
        return Arrays.stream(requiredFields.split(",")).filter(FIELDS::containsKey).toList();
    }

    /** Names of the mandatory details this document lacks. A review interval stands in for the review date. */
    public List<String> missingIn(Document d) {
        return required().stream()
                .filter(f -> !(f.equals("reviewDate") && reviewMonths != null))
                .map(FIELDS::get)
                .filter(f -> { Object v = f.value().apply(d); return v == null || v.toString().isBlank(); })
                .map(Field::label).toList();
    }
}
