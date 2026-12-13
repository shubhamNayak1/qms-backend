package com.qms.module.qms.common.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * One row per dept-attachment upload event. The newest version mirrors
 * the current attachment_ref on qms_department_attachments; older rows
 * exist only to answer "what was uploaded before the re-upload?"
 */
@Entity
@Table(name = "qms_attachment_versions",
       indexes = { @Index(name = "idx_qav_row", columnList = "attachment_row_id") })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QmsAttachmentVersion extends BaseEntity {

    @Column(name = "attachment_row_id", nullable = false)
    private Long attachmentRowId;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Column(name = "attachment_ref", nullable = false, length = 255)
    private String attachmentRef;

    @Column(name = "attachment_note", columnDefinition = "TEXT")
    private String attachmentNote;

    @Column(name = "uploaded_by_id")
    private Long uploadedById;

    @Column(name = "uploaded_by_name", length = 150)
    private String uploadedByName;

    @Column(name = "uploaded_at", nullable = false)
    @Builder.Default
    private LocalDateTime uploadedAt = LocalDateTime.now();
}
