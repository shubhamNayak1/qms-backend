package com.qms.module.qms.documents;

import com.qms.common.enums.QmsRecordType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A DMS document that belongs to a QMS record, with the version that was current when it was added. */
@Entity
@Table(name = "qms_record_documents")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecordDocument {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Enumerated(EnumType.STRING) @Column(name = "record_type", nullable = false, length = 30) private QmsRecordType recordType;
    @Column(name = "record_id", nullable = false) private Long recordId;
    @Column(name = "record_number", length = 50) private String recordNumber;
    @Column(name = "doc_number", nullable = false, length = 40) private String docNumber;
    @Column(name = "document_id", nullable = false) private Long documentId;
    @Column(nullable = false, length = 10) private String version;
    @Column(name = "added_by_name", nullable = false) private String addedByName;
    @Column(name = "added_at", nullable = false) private LocalDateTime addedAt;
    @Column(name = "ended_by_name") private String endedByName;
    @Column(name = "ended_at") private LocalDateTime endedAt;
    @Column(name = "end_reason") private String endReason;
}
