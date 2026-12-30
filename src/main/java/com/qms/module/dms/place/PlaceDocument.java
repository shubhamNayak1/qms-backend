package com.qms.module.dms.place;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A document used at a place, whatever its version. */
@Entity
@Table(name = "dms_place_documents")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PlaceDocument {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "place_id", nullable = false) private Long placeId;
    @Column(name = "doc_number", nullable = false, length = 40) private String docNumber;
    @Column(name = "added_by_name", nullable = false) private String addedByName;
    @Column(name = "added_at", nullable = false) private LocalDateTime addedAt;
    @Column(name = "ended_by_name") private String endedByName;
    @Column(name = "ended_at") private LocalDateTime endedAt;
}
