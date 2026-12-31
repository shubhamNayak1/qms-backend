package com.qms.module.dms.copy;

import com.qms.module.dms.enums.DocumentCopyType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One numbered copy of one version. Its number is never used again, whatever happens to the copy. */
@Entity
@Table(name = "dms_copies")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder(toBuilder = true)
public class DocumentCopy {

    public enum Medium { PRINTED, ELECTRONIC }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "copy_number", nullable = false, updatable = false) private String copyNumber;
    @Column(name = "sequence_no", nullable = false, updatable = false) private Integer sequenceNo;
    /** Random part of the QR link. */
    @Column(name = "check_code",  nullable = false, updatable = false) private String checkCode;
    @Column(name = "document_id", nullable = false, updatable = false) private Long documentId;
    @Column(name = "doc_number",  nullable = false, updatable = false) private String docNumber;
    @Column(name = "version",     nullable = false, updatable = false) private String version;
    @Enumerated(EnumType.STRING) @Column(name = "type",   nullable = false, updatable = false) private DocumentCopyType type;
    @Enumerated(EnumType.STRING) @Column(name = "medium", nullable = false, updatable = false) private Medium medium;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false) private CopyStatus status;

    /** Who keeps the copy: a user, or just a name. */
    @Column(name = "custodian_id")   private Long custodianId;
    @Column(name = "custodian_name") private String custodianName;
    @Column(name = "department")     private String department;
    @Column(name = "location")       private String location;
    @Column(name = "reason")         private String reason;
    @Column(name = "expires_on")     private LocalDate expiresOn;

    /** What was certified, and the checksum of the file it was compared with. Only for certified true copies. */
    @Column(name = "statement",       updatable = false) private String statement;
    @Column(name = "source_checksum", updatable = false) private String sourceChecksum;

    @Column(name = "issued_by_id",   updatable = false) private Long issuedById;
    @Column(name = "issued_by_name", nullable = false, updatable = false) private String issuedByName;
    @Column(name = "issued_at",      nullable = false, updatable = false) private LocalDateTime issuedAt;
    @Column(name = "received_at")    private LocalDateTime receivedAt;

    @Column(name = "recalled_at")    private LocalDateTime recalledAt;
    @Column(name = "recall_reason")  private String recallReason;
    @Column(name = "return_by")      private LocalDate returnBy;

    @Column(name = "closed_at")      private LocalDateTime closedAt;
    @Column(name = "closed_by_name") private String closedByName;
    @Column(name = "closing_note")   private String closingNote;
    @Column(name = "replaces_id", updatable = false) private Long replacesId;

    /** 1 = printed once; every reprint counts one more. */
    @Builder.Default
    @Column(name = "print_count", nullable = false) private int printCount = 1;

    /** "Ravi Kumar, Packaging line 2" */
    public String place() {
        return java.util.stream.Stream.of(custodianName, department, location)
                .filter(s -> s != null && !s.isBlank()).collect(java.util.stream.Collectors.joining(", "));
    }

    public boolean overdue(LocalDate today) {
        return status == CopyStatus.RECALLED && returnBy != null && returnBy.isBefore(today);
    }
}
