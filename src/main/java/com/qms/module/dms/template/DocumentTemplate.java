package com.qms.module.dms.template;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A Word or Excel file new documents are written in, with the company's logo, header and footer. */
@Entity
@Table(name = "dms_templates")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DocumentTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 150) private String name;
    /** The type it is for; null = any. */
    @Column(length = 30) private String category;
    @Column(name = "file_name", nullable = false) private String fileName;
    @Column(name = "mime_type", nullable = false) private String mimeType;
    @Column(name = "storage_key", nullable = false) private String storageKey;
    @Column(nullable = false) @Builder.Default private Boolean active = true;
    @Column(name = "created_by_name", nullable = false) private String createdByName;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
}
