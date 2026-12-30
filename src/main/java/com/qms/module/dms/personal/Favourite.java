package com.qms.module.dms.personal;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A document someone wants to find quickly. */
@Entity
@Table(name = "dms_favourites")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Favourite {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(name = "doc_number", nullable = false, length = 40) private String docNumber;
    @Column(nullable = false) private Boolean active;
    @Column(name = "changed_at", nullable = false) private LocalDateTime changedAt;
}
