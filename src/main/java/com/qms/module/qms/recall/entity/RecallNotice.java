package com.qms.module.qms.recall.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "qms_recall_notice")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecallNotice extends BaseEntity {

    public enum Kind { REGULATOR, DISTRIBUTOR, CUSTOMER, PUBLIC_NOTICE }

    @Column(name = "recall_id", nullable = false) private Long recallId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 30)
    private Kind kind;

    @Column(name = "sent_to",       nullable = false, length = 255) private String  sentTo;
    @Column(name = "subject",       length = 255)                    private String  subject;
    @Column(name = "body",          columnDefinition = "TEXT")       private String  body;
    @Column(name = "sent_at",       nullable = false)                private LocalDateTime sentAt;
    @Column(name = "sent_by_name",  length = 150)                    private String  sentByName;
    @Column(name = "attachment_ref",length = 500)                    private String  attachmentRef;
}
