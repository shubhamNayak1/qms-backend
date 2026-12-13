package com.qms.module.dms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Phase 4 Stage 8G (UR-08) — audit trail of admin overrides that pulled
 * SUPERSEDED / OBSOLETE / WITHDRAWN document copies for audit review.
 * Separate from qms_document_download_log so the main table stays
 * focused on live-doc downloads.
 */
@Entity
@Table(name = "qms_dms_archived_download_log",
       indexes = {
           @Index(name = "idx_archived_dl_document", columnList = "document_id"),
           @Index(name = "idx_archived_dl_user",     columnList = "user_id,downloaded_at")
       })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ArchivedDownloadLog {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "document_id", nullable = false) private Long documentId;
    @Column(name = "doc_number",  nullable = false, length = 80) private String docNumber;
    @Column(name = "version", length = 16) private String version;

    /** Document.status at the moment of override — stored for audit replay. */
    @Column(name = "status", nullable = false, length = 30) private String status;

    @Column(name = "user_id") private Long userId;
    @Column(name = "username", nullable = false, length = 150) private String username;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "ip_address", length = 64) private String ipAddress;
    @Column(name = "user_agent", length = 500) private String userAgent;

    /** FK-style link to qms_esignatures row — the password-attestation record. */
    @Column(name = "signature_id") private Long signatureId;

    @Column(name = "downloaded_at", nullable = false) private LocalDateTime downloadedAt;

    @PrePersist private void onCreate() {
        if (downloadedAt == null) downloadedAt = LocalDateTime.now();
    }
}
