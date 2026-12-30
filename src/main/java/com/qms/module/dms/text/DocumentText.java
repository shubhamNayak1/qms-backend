package com.qms.module.dms.text;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** The words of a file, taken out once so that they can be searched and compared. */
@Entity
@Table(name = "dms_texts")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class DocumentText {
    @Id @Column(name = "document_id") private Long documentId;
    @Column(nullable = false, columnDefinition = "TEXT") private String content;
    /** Why there is no text, or not all of it. */
    @Column(length = 300) private String note;
    @Column(name = "taken_at", nullable = false) private LocalDateTime takenAt;
}
