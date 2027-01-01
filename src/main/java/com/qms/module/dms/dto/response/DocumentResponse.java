package com.qms.module.dms.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qms.module.dms.enums.AccessLevel;
import com.qms.module.dms.enums.DocumentStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DocumentResponse {

    private Long            id;
    private String          docNumber;
    private String          version;
    private String          fullVersion;
    private Integer         majorVersion;
    private Integer         minorVersion;
    private String          title;
    private String          description;
    private String category;
    private DocumentStatus  status;
    private AccessLevel     accessLevel;
    private String          department;
    private String          tags;
    private String          site;
    private String          process;
    private com.qms.module.dms.enums.RiskLevel riskLevel;
    private String          retentionCategory;
    private String          paperLocation;      // set when there is no file
    private boolean         hasFile;
    private boolean         written;            // in the application, not uploaded

    // Ownership
    private Long   ownerId;
    private String ownerName;
    private Long   authorId;
    private String authorName;

    // File info (safe subset — never expose storageKey)
    private String originalFilename;
    private String mimeType;
    private Long   fileSizeBytes;
    private String fileSizeHuman;          // e.g. "2.3 MB"
    private String sha256Checksum;
    private String sourceFilename;         // the file the PDF was made from
    private String sourceSizeHuman;
    private boolean needsPdf;              // before it can go to review

    // Dates
    private LocalDate     effectiveDate;
    private LocalDate     expiryDate;
    private LocalDate     reviewDate;
    private LocalDateTime publishedAt;
    private LocalDateTime obsoletedAt;

    // Approval
    private Long          approvedById;
    private String        approvedByName;
    private LocalDateTime approvedAt;
    private String        approvalComments;
    private String        rejectionReason;

    // Versioning
    private Long   parentId;
    private String changeSummary;
    private Boolean isControlled;
    private Long    downloadCount;
    /** The settings only allow reading it on screen. */
    private boolean downloadOff;

    // Computed flags
    private boolean expired;
    private boolean expiringSoon;
    private boolean dueForReview;

    // Workflow
    private Set<DocumentStatus> allowedTransitions;
    private List<ApprovalResponse> approvals;

    // Audit
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String        createdBy;
    private String        updatedBy;

    // Download URL (populated on download request, not on list/get)
    private String downloadUrl;     // signed URL for cloud, or null for local (use /download endpoint)

    private boolean disabled;

    /** Approved, and becomes effective by itself on effectiveDate. */
    private boolean scheduled;

    // For the person asking (only on the single-document call)
    private Boolean       authoredByMe;        // may not approve this version
    private Boolean       approvedByMe;
    private String        newVersionProblem;   // why no new version can be started; null = allowed
    private Boolean       readRequired;        // effective controlled document
    private Integer readersAsked;     // approved, not in use yet: people asked to read it before that
    private Integer readersDone;
    private java.time.LocalDate readDueOn;     // I was asked to read it by this day
    private java.time.LocalDate closedOn;
    private java.time.LocalDate retainUntil;   // kept at least until then
    private java.time.LocalDateTime archivedAt;
    private String        archivedByName;
    private String        holdReason;          // on legal hold
    private String        holdByName;
    private java.time.LocalDateTime holdSince;
    private Boolean       favourite;
    private Boolean       majorVersions;       // a new version can be 1.1 or 2.0
    private Long          readLogId;           // my download that still waits for "read and understood"
    private LocalDateTime readAcknowledgedAt;  // when I confirmed reading this version
    private Set<String>   actions;             // what I can do with it now
    private List<PersonResponse> approvers;    // chosen approvers who have not decided yet

    private com.qms.module.dms.enums.ApprovalStep step;   // while under review
    private LocalDate     stepDueOn;
    private boolean       inOrder;             // approvers decide one after another, in the order of the list
    private Integer       approversNeeded;     // so many people must approve
    private Integer       approvalsGiven;      // in the current round
    private boolean       reviewStep;          // this type is reviewed before it is approved
    private List<String>  missingDetails;      // mandatory for the type and still empty
    private String        publisher;
    private String        edition;
    private String        sourceLink;
    private boolean       temporary;
    private String        emergencyReason;
    private String        emergencyByName;
    private LocalDate     emergencyCheckBy;    // set while the approval is still missing
    private String        releaseProblem;      // open actions of its change requests
    private Long          currentId;           // the effective version, when this one is closed
    private String        currentVersion;

    private LocalDateTime submittedAt;
    private String        submittedByName;
    private String        submissionComment;
    private String        closingReason;       // why it was withdrawn or made obsolete
}
