package com.qms.module.qms.common.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Many-to-many between a Change Control and the DMS document(s) it updates.
 * Block #16 — a doc controller needs to see "what CCs touched this SOP";
 * the reverse view lets a CC reviewer see which docs ship with this change.
 */
@Entity
@Table(name = "qms_cc_document_links",
       indexes = {
         @Index(name = "idx_ccdoc_cc",  columnList = "change_control_id"),
         @Index(name = "idx_ccdoc_doc", columnList = "document_id")
       })
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class QmsCcDocumentLink extends BaseEntity {

    @Column(name = "change_control_id", nullable = false)
    private Long changeControlId;

    @Column(name = "document_id", nullable = false)
    private Long documentId;

    @Column(name = "document_number", length = 80)
    private String documentNumber;

    @Column(name = "document_title", length = 255)
    private String documentTitle;

    @Column(name = "linked_by_id")
    private Long linkedById;

    @Column(name = "linked_by_name", length = 160)
    private String linkedByName;

    @Column(name = "linked_at", nullable = false)
    private LocalDateTime linkedAt;
}
