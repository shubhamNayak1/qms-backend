package com.qms.module.dms.entity;

import com.qms.common.base.BaseEntity;
import com.qms.module.dms.enums.AccessLevel;
import com.qms.module.dms.enums.ApprovalStep;
import com.qms.module.dms.enums.RiskLevel;
import com.qms.module.dms.enums.DocumentStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Document metadata entity.
 *
 * Design decisions:
 * ──────────────────
 * 1. This entity stores ONLY metadata — never the file bytes.
 *    File content lives in the storage backend (local FS / S3 / Azure).
 *    The storage_key column is the opaque path/key to locate the file.
 *
 * 2. Version family grouping:
 *    All versions of the same document share a doc_number.
 *    The parent_id links each version to its immediate predecessor.
 *    Querying by doc_number + ORDER BY version gives the full history.
 *
 * 3. Controlled distribution:
 *    is_controlled = true means the document is subject to
 *    version-controlled distribution and acknowledgement tracking.
 *
 * 4. Checksum:
 *    sha256_checksum is computed on upload and verified on download,
 *    providing tamper-evidence without relying on storage backend integrity.
 */
@Entity
@Table(
    name = "dms_documents",
    indexes = {
        @Index(name = "idx_doc_number",     columnList = "doc_number"),
        @Index(name = "idx_doc_status",     columnList = "status"),
        @Index(name = "idx_doc_category",   columnList = "category"),
        @Index(name = "idx_doc_department", columnList = "department"),
        @Index(name = "idx_doc_effective",  columnList = "effective_date"),
        @Index(name = "idx_doc_expiry",     columnList = "expiry_date"),
        @Index(name = "idx_doc_parent",     columnList = "parent_id"),
        @Index(name = "idx_doc_deleted",    columnList = "is_deleted")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Document extends BaseEntity {

    // ── Identity ─────────────────────────────────────────────

    /**
     * Business document number — shared across all versions.
     * Format: DOC-{CATEGORY_PREFIX}-{YYYYMM}-{NNNN}
     * e.g. DOC-SOP-202404-0001
     */
    @Column(name = "doc_number", nullable = false, length = 40)
    private String docNumber;

    /**
     * Semantic version string.
     * Major versions (1.0, 2.0) = significant content changes.
     * Minor versions (1.1, 1.2) = minor corrections within same major.
     */
    @Column(name = "version", nullable = false, length = 10)
    private String version;

    /** Major version number — used to detect backward-incompatible changes. */
    @Column(name = "major_version", nullable = false)
    private Integer majorVersion;

    /** Minor version number. */
    @Column(name = "minor_version", nullable = false)
    private Integer minorVersion;

    // ── Classification ────────────────────────────────────────

    @Column(name = "title", nullable = false, length = 300)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** Code of the document type. */
    @Column(name = "category", nullable = false, length = 30)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private DocumentStatus status = DocumentStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "access_level", nullable = false, length = 20)
    @Builder.Default
    private AccessLevel accessLevel = AccessLevel.PUBLIC;

    @Column(name = "department", length = 100)
    private String department;

    @Column(name = "site", length = 150)
    private String site;

    @Column(name = "process", length = 150)
    private String process;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 10)
    private RiskLevel riskLevel;

    /** How long and where it is kept, in the customer's own words, e.g. "Batch records, 7 years". */
    @Column(name = "retention_category", length = 100)
    private String retentionCategory;

    /** The day it became obsolete, superseded or withdrawn. */
    @Column(name = "closed_on") private LocalDate closedOn;
    /** Kept at least until this day, after the retention time of its type. */
    @Column(name = "retain_until") private LocalDate retainUntil;
    /** In the archive: out of the everyday lists, never destroyed. */
    @Column(name = "archived_at") private LocalDateTime archivedAt;
    @Column(name = "archived_by_name", length = 150) private String archivedByName;

    @Column(name = "tags", length = 500)
    private String tags;   // comma-separated keywords for search

    // ── Ownership ─────────────────────────────────────────────

    @Column(name = "owner_id")
    private Long ownerId;

    @Column(name = "owner_name", length = 150)
    private String ownerName;

    @Column(name = "author_id")
    private Long authorId;

    @Column(name = "author_name", length = 150)
    private String authorName;

    // ── File metadata ─────────────────────────────────────────

    /** Original filename as uploaded by the user. */
    @Column(name = "original_filename", length = 255)
    private String originalFilename;

    /**
     * Opaque storage key — interpreted by the active StorageService.
     * Local: relative path from storage root.
     * S3: "bucket/prefix/uuid-filename.pdf"
     * Never expose this to the client — it reveals storage topology.
     */
    @Column(name = "storage_key", length = 1000)
    private String storageKey;

    /** MIME type detected by Apache Tika (not trusted from the browser). */
    @Column(name = "mime_type", length = 100)
    private String mimeType;

    /** File size in bytes. */
    @Column(name = "file_size_bytes")
    private Long fileSizeBytes;

    /**
     * SHA-256 hex digest of the raw file bytes.
     * Computed at upload time. Verified on every download to detect tampering.
     */
    @Column(name = "sha256_checksum", length = 64)
    private String sha256Checksum;

    /** What the PDF was made from (Word, Excel, …): kept for writing the next version. */
    @Column(name = "source_storage_key", length = 1000) private String sourceStorageKey;
    @Column(name = "source_filename", length = 255)     private String sourceFilename;
    @Column(name = "source_mime_type", length = 100)    private String sourceMimeType;
    @Column(name = "source_size_bytes")                 private Long   sourceSizeBytes;
    @Column(name = "source_checksum", length = 64)      private String sourceChecksum;

    /** Written in the application; the file is made from the text (dms_written_texts). */
    @Column(name = "written", nullable = false)
    @Builder.Default
    private Boolean written = false;

    /** Where the paper original is, for a document that has no file. */
    @Column(name = "paper_location", length = 300)
    private String paperLocation;

    /** An external document: who publishes it, which edition, and where to find it online. */
    @Column(name = "publisher", length = 150)   private String publisher;
    @Column(name = "edition", length = 100)     private String edition;
    @Column(name = "source_link", length = 500) private String sourceLink;

    /** A temporary instruction: it always has an expiry date and becomes obsolete by itself. */
    @Column(name = "temporary", nullable = false)
    @Builder.Default
    private Boolean temporary = false;

    // ── Emergency release: effective first, approved afterwards ──
    @Column(name = "emergency_reason", length = 1000)      private String emergencyReason;
    @Column(name = "emergency_by_id")                      private Long emergencyById;
    @Column(name = "emergency_by_name", length = 150)      private String emergencyByName;
    @Column(name = "emergency_check_by")                   private LocalDate emergencyCheckBy;
    @Column(name = "emergency_checked_at")                 private LocalDateTime emergencyCheckedAt;
    @Column(name = "emergency_checked_name", length = 150) private String emergencyCheckedName;

    // ── Dates ─────────────────────────────────────────────────

    @Column(name = "effective_date")
    private LocalDate effectiveDate;

    /** Approvals this version needs, fixed when it was submitted. */
    @Column(name = "approvers_needed")
    private Integer approversNeeded;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "review_date")
    private LocalDate reviewDate;

    /** Set by ReviewDueScheduler when a reminder fires, so it fires once per cycle. */
    @Column(name = "review_due_notified_at")
    private LocalDateTime reviewDueNotifiedAt;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "obsoleted_at")
    private LocalDateTime obsoletedAt;

    // ── Approval ─────────────────────────────────────────────

    @Column(name = "approved_by_id")
    private Long approvedById;

    @Column(name = "approved_by_name", length = 150)
    private String approvedByName;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "approval_comments", length = 1000)
    private String approvalComments;

    @Column(name = "rejection_reason", length = 1000)
    private String rejectionReason;

    /** Where the review stands; null for documents submitted before there were steps. */
    @Enumerated(EnumType.STRING)
    @Column(name = "step", length = 10)
    private ApprovalStep step;

    @Column(name = "step_due_on")
    private LocalDate stepDueOn;

    /** The day the last reminder for this step went out. */
    @Column(name = "step_told_on")
    private LocalDate stepToldOn;

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    @Column(name = "submitted_by_name", length = 150)
    private String submittedByName;

    @Column(name = "submission_comment", length = 1000)
    private String submissionComment;

    /** Why it was withdrawn or made obsolete. */
    @Column(name = "closing_reason", length = 1000)
    private String closingReason;

    // ── Versioning ────────────────────────────────────────────

    /**
     * Points to the immediately preceding version of this document.
     * Null for the first version.
     */
    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "change_summary", columnDefinition = "TEXT")
    private String changeSummary;

    /** Whether this document is subject to controlled distribution. */
    @Column(name = "is_controlled", nullable = false)
    @Builder.Default
    private Boolean isControlled = true;

    /** Download count — tracked for compliance reporting. */
    @Column(name = "download_count", nullable = false)
    @Builder.Default
    private Long downloadCount = 0L;

    // ── One-to-many: approval history ─────────────────────────

    @OneToMany(mappedBy = "document", cascade = CascadeType.ALL,
               orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<DocumentApproval> approvals = new ArrayList<>();

    // ── Convenience helpers ───────────────────────────────────

    public boolean isEffective()  { return status == DocumentStatus.EFFECTIVE; }
    /** In use after an emergency release and not approved yet. */
    public boolean needsEmergencyCheck() { return isEffective() && emergencyReason != null && emergencyCheckedAt == null; }
    public boolean hasFile()      { return storageKey != null; }
    public boolean hasSource()    { return sourceStorageKey != null; }
    public boolean isPdf()        { return mimeType != null && mimeType.toLowerCase(java.util.Locale.ROOT).contains("pdf"); }
    /** Only a PDF can be read on screen, stamped, and issued as a numbered copy. */
    public boolean needsPdf()     { return hasFile() && !isPdf(); }

    /** Puts this PDF in as the file of the document. The file it had becomes the source, unless that was a PDF, too. */
    public void takePdf(String key, String name, String mime, long size, String checksum) {
        if (needsPdf()) {
            sourceStorageKey = storageKey; sourceFilename = originalFilename; sourceMimeType = mimeType;
            sourceSizeBytes = fileSizeBytes; sourceChecksum = sha256Checksum;
        }
        storageKey = key; originalFilename = name; mimeType = mime; fileSizeBytes = size; sha256Checksum = checksum;
    }
    public ApprovalStep currentStep() { return step == null ? ApprovalStep.APPROVAL : step; }
    public boolean isDraft()      { return status == DocumentStatus.DRAFT; }
    public boolean isTerminal()   {
        return status == DocumentStatus.OBSOLETE
            || status == DocumentStatus.WITHDRAWN
            || status == DocumentStatus.SUPERSEDED;
    }

    /** Approved and published with a later effective date: not live yet. */
    public boolean isScheduled()  { return status == DocumentStatus.APPROVED && publishedAt != null; }

    public boolean isExpired() {
        return expiryDate != null && LocalDate.now().isAfter(expiryDate);
    }

    public boolean isExpiringSoon(int warningDays) {
        return expiryDate != null
            && !isExpired()
            && !LocalDate.now().plusDays(warningDays).isBefore(expiryDate);
    }

    /** Human-readable full version string. */
    public String getFullVersion() {
        return majorVersion + "." + minorVersion;
    }

    public void incrementDownloadCount() {
        this.downloadCount = (this.downloadCount == null ? 0L : this.downloadCount) + 1;
    }
}
