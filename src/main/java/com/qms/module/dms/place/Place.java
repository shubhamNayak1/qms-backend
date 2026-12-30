package com.qms.module.dms.place;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A room, line or machine where documents are used. */
@Entity
@Table(name = "dms_places")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Place {

    public enum Kind { ROOM, LINE, EQUIPMENT, OTHER }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 150) private String name;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private Kind kind;
    @Column(length = 150) private String department;
    /** In the QR code on the wall. It never changes, so labels stay valid. */
    @Column(nullable = false, length = 40, updatable = false) private String code;
    @Column(nullable = false) @Builder.Default private Boolean active = true;
    @Column(name = "created_by_name", nullable = false) private String createdByName;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
}
