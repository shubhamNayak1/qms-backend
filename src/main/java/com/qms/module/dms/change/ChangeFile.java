package com.qms.module.dms.change;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A file that supports a request. It is never taken away again. */
@Entity
@Table(name = "dms_change_files")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeFile {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "request_id", nullable = false, updatable = false) private Long requestId;
    @Column(nullable = false, updatable = false) private String name;
    @Column(name = "storage_key", nullable = false, updatable = false) private String storageKey;
    @Column(name = "mime_type", nullable = false, updatable = false) private String mimeType;
    @Column(name = "size_bytes", nullable = false, updatable = false) private Long sizeBytes;
    @Column(nullable = false, updatable = false) private String checksum;
    @Column(name = "added_by_name", nullable = false, updatable = false) private String addedByName;
    @Column(name = "added_at", nullable = false, updatable = false) private LocalDateTime addedAt;
}
