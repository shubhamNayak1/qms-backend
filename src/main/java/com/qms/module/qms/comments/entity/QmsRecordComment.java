package com.qms.module.qms.comments.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_record_comments")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class QmsRecordComment extends BaseEntity {

    @Column(name = "record_type", nullable = false, length = 40)
    private String recordType;

    @Column(name = "record_id", nullable = false)
    private Long recordId;

    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "author_id", nullable = false)
    private Long authorId;

    @Column(name = "author_name", length = 160)
    private String authorName;

    @Column(name = "html_body", nullable = false, columnDefinition = "TEXT")
    private String htmlBody;

    @Column(name = "plain_body", nullable = false, columnDefinition = "TEXT")
    private String plainBody;

    @Column(name = "mentions_json", columnDefinition = "TEXT")
    private String mentionsJson;

    @Column(name = "posted_at", nullable = false)
    private LocalDateTime postedAt;

    @Column(name = "edited_at")
    private LocalDateTime editedAt;

    /**
     * Phase 4 Stage 6C — comment visibility. INTERNAL rows are visible only
     * to QA roles; EXTERNAL rows are visible to every reader of the record.
     * Existing rows default to EXTERNAL (see V84 migration) so no comment
     * suddenly disappears from a thread.
     */
    public enum Visibility { INTERNAL, EXTERNAL }

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 10)
    @Builder.Default
    private Visibility visibility = Visibility.EXTERNAL;
}
